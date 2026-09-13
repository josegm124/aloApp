package com.cead.gmail.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.GetEmailUseCase;
import com.cead.gmail.application.GmailAccessTokenResolver;
import com.cead.gmail.application.GmailAccountResolver;
import com.cead.gmail.application.GoogleOAuthTokensCodec;
import com.cead.gmail.domain.EmailMessage;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.gmail.support.FakeGoogleOAuthConnectFlow;
import com.cead.gmail.support.StubGmailClient;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FixedUsageLimitProvider;
import com.cead.platform.support.FixedUsagePeriodProvider;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import com.cead.platform.support.InMemoryUsageCounterRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GetEmailLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker = new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final StubGmailClient gmailClient = new StubGmailClient();
    private final GetEmailUseCase useCase =
            new GetEmailUseCase(
                    new GmailAccountResolver(integrations),
                    new GmailAccessTokenResolver(integrations, secrets, new FakeGoogleOAuthConnectFlow(clock), clock),
                    gmailClient);
    private final GetEmailLambdaHandler handler = new GetEmailLambdaHandler(useCase, entitlementChecker, usageChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String messageId) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withPathParameters(Map.of("messageId", messageId));
    }

    @Test
    void returnsTheFullMessageIncludingBodyInTheResponseButNotInTheAuditRecord() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        String integrationId = GmailIntegrationId.forEmail("a@example.com");
        secrets.store("ref", GoogleOAuthTokensCodec.serialize(new GoogleOAuthTokens("token-a", "r", clock.instant().plus(Duration.ofHours(1)))));
        integrations.save(new IntegrationMetadata(userId, integrationId, "GMAIL", "a@example.com", "ref", IntegrationStatus.ACTIVE));
        gmailClient.messagesById.put(
                "m1",
                new EmailMessage("m1", "t1", "a@example.com", "sender", List.of(), "subj", Instant.EPOCH, false, "snip", "SENSITIVE BODY TEXT", List.of(), List.of()));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "m1"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("SENSITIVE BODY TEXT");
        assertThat(audit.records()).hasSize(1);
        // The audit trail itself must never carry email body content.
        assertThat(audit.records().toString()).doesNotContain("SENSITIVE BODY TEXT");
    }

    @Test
    void successfulGetIncrementsUsageExactlyOnce() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        secrets.store("ref", GoogleOAuthTokensCodec.serialize(new GoogleOAuthTokens("token-a", "r", clock.instant().plus(Duration.ofHours(1)))));
        integrations.save(new IntegrationMetadata(userId, GmailIntegrationId.forEmail("a@example.com"), "GMAIL", "a@example.com", "ref", IntegrationStatus.ACTIVE));
        gmailClient.messagesById.put(
                "m1", new EmailMessage("m1", "t1", "a@example.com", "sender", List.of(), "subj", Instant.EPOCH, false, "snip", "body", List.of(), List.of()));

        handler.handleRequest(eventFor(userId.value(), "m1"), null);

        assertThat(usageCounters.getUsed(userId, "GMAIL", "TEST-PERIOD-1")).isEqualTo(1);
    }

    @Test
    void downstreamProviderFailureReleasesTheReservation_usageEndsAtZero() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        secrets.store("ref", GoogleOAuthTokensCodec.serialize(new GoogleOAuthTokens("token-a", "r", clock.instant().plus(Duration.ofHours(1)))));
        integrations.save(new IntegrationMetadata(userId, GmailIntegrationId.forEmail("a@example.com"), "GMAIL", "a@example.com", "ref", IntegrationStatus.ACTIVE));
        // "never-registered" is deliberately absent from gmailClient.messagesById - StubGmailClient
        // throws for an unknown messageId, unlike List/Search's per-account error isolation.

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "never-registered"), null);

        assertThat(response.getStatusCode()).isEqualTo(500);
        assertThat(usageCounters.getUsed(userId, "GMAIL", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void missingMessageIdIsAValidationError() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId.value()));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(new APIGatewayProxyRequestEvent().withRequestContext(requestContext), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
    }
}
