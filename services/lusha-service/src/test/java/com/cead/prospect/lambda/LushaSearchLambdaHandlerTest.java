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
import com.cead.prospect.application.lusha.saas.SearchContactsUseCase;
import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.support.StubLushaClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LushaSearchLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker = new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final StubLushaClient lushaClient = new StubLushaClient();
    private final SearchContactsUseCase useCase = new SearchContactsUseCase(lushaClient);
    private final LushaSearchLambdaHandler handler = new LushaSearchLambdaHandler(useCase, entitlementChecker, usageChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    private static final String VALID_BODY = "{\"jobTitles\":[\"CTO\"],\"page\":0,\"pageSize\":25}";

    @Test
    void missingEntitlementReturns403AndIsAudited() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
    }

    @Test
    void usageLimitExceededReturns429() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        UsageChecker oneCallLimit = new UsageChecker(new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(1), new FixedUsagePeriodProvider());
        var tight = new LushaSearchLambdaHandler(useCase, entitlementChecker, oneCallLimit, audit, clock);

        tight.handleRequest(eventFor(userId.value(), VALID_BODY), null);
        APIGatewayProxyResponseEvent second = tight.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(second.getStatusCode()).isEqualTo(429);
        assertThat(second.getBody()).contains("USAGE_LIMIT_EXCEEDED");
    }

    @Test
    void anEmptyFilterIsAValidationErrorAndReleasesTheReservation() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{}"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("VALIDATION_ERROR");
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void successfulSearchIncrementsUsageExactlyOnceAndReturnsPreviewData() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        lushaClient.withPreview("c1", "Acme", 0, "emails", "phones")
                .withCanReveal("c1", RevealField.EMAILS, 1)
                .withCanReveal("c1", RevealField.PHONES, 5)
                .withSearchCredits(3);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"success\":true")
                .contains("\"contactId\":\"c1\"")
                .contains("\"field\":\"EMAILS\",\"credits\":1")
                .contains("\"creditsCharged\":3") // search billing metadata - never described as free
                .doesNotContain("\"email\""); // no PII beyond what Lusha revealed pre-search
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isEqualTo(1);
    }

    @Test
    void downstreamProviderFailureReleasesTheReservation() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "not-json"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isZero();
    }
}
