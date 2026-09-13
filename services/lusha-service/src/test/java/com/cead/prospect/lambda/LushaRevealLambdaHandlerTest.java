package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FixedUsageLimitProvider;
import com.cead.platform.support.FixedUsagePeriodProvider;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryUsageCounterRepository;
import com.cead.prospect.application.lusha.saas.RevealContactsUseCase;
import com.cead.prospect.support.StubLushaClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LushaRevealLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker = new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final StubLushaClient lushaClient = new StubLushaClient();
    private final RevealContactsUseCase useCase = new RevealContactsUseCase(lushaClient);
    private final LushaRevealLambdaHandler handler = new LushaRevealLambdaHandler(useCase, entitlementChecker, usageChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    private UserId activeUser() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        return userId;
    }

    private static String bodyOneContactEmail(boolean confirmSpend, int maxCredits) {
        return """
                {"contacts":[{"contactId":"c1","canReveal":[{"field":"EMAILS","credits":1}]}],
                 "requestedFields":["EMAILS"],"confirmSpend":%s,"maxCredits":%d}"""
                .formatted(confirmSpend, maxCredits);
    }

    @Test
    void missingConfirmSpendBlocksWithStructuredErrorAndReleasesTheReservation() {
        UserId userId = activeUser();
        lushaClient.withCreditsAvailable(1000);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), bodyOneContactEmail(false, 10)), null);

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(response.getBody()).contains("CREDIT_CONFIRMATION_REQUIRED");
        assertThat(lushaClient.enrichCalls).isEmpty();
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void costExceedingMaxCreditsBlocksWithCreditCostChangedAndReleasesTheReservation() {
        UserId userId = activeUser();
        lushaClient.withCreditsAvailable(1000);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), bodyOneContactEmail(true, 0)), null);

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(response.getBody())
                .contains("CREDIT_COST_CHANGED")
                .contains("\"quotedCredits\":0")
                .contains("\"currentRequiredCredits\":1");
        assertThat(lushaClient.enrichCalls).isEmpty();
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void insufficientProviderCreditsBlocksWithProviderCreditsExhaustedAndReleasesTheReservation() {
        UserId userId = activeUser();
        lushaClient.withCreditsAvailable(0);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), bodyOneContactEmail(true, 10)), null);

        assertThat(response.getStatusCode()).isEqualTo(402);
        assertThat(response.getBody()).contains("PROVIDER_CREDITS_EXHAUSTED");
        assertThat(lushaClient.enrichCalls).isEmpty();
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void successfulRevealIncrementsAloAppUsageExactlyOnceAndReturnsActualCreditsCharged() {
        UserId userId = activeUser();
        lushaClient.withCreditsAvailable(1000).withEnrichCredits(1);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), bodyOneContactEmail(true, 10)), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"estimatedCredits\":1")
                .contains("\"creditsCharged\":1")
                .contains("\"contactsRevealed\":1");
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isEqualTo(1);
        assertThat(lushaClient.enrichCalls).containsExactly(java.util.List.of("c1"));
    }

    @Test
    void aloAppUsageQuotaIsIndependentFromLushaProviderCredits() {
        // aloApp allowance plenty, provider credits exhausted - the aloApp side must not mask this.
        UserId userId = activeUser();
        lushaClient.withCreditsAvailable(0);

        handler.handleRequest(eventFor(userId.value(), bodyOneContactEmail(true, 10)), null);

        // Blocked by the provider, not aloApp - the aloApp reservation was released, not consumed.
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void internalLushaCallsDoNotMultiplyAloAppUsage() {
        UserId userId = activeUser();
        lushaClient.withCreditsAvailable(1000).withEnrichCredits(2);
        String body =
                """
                {"contacts":[{"contactId":"c1","canReveal":[{"field":"EMAILS","credits":1}]},
                              {"contactId":"c2","canReveal":[{"field":"EMAILS","credits":1}]}],
                 "requestedFields":["EMAILS"],"confirmSpend":true,"maxCredits":10}""";

        handler.handleRequest(eventFor(userId.value(), body), null);

        // One aloApp business action (one reveal call, two contacts, one internal enrich batch).
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isEqualTo(1);
        assertThat(lushaClient.enrichCalls).hasSize(1);
    }

    @Test
    void auditRecordsTheAction() {
        UserId userId = activeUser();
        lushaClient.withCreditsAvailable(1000).withEnrichCredits(1);

        handler.handleRequest(eventFor(userId.value(), bodyOneContactEmail(true, 10)), null);

        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).action()).isEqualTo("reveal_contacts");
        assertThat(audit.records().get(0).product()).isEqualTo("LUSHA");
        assertThat(audit.records().get(0).success()).isTrue();
    }
}
