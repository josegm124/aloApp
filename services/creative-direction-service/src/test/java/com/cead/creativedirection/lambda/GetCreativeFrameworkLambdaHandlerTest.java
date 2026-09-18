package com.cead.creativedirection.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.creativedirection.application.GetCreativeFrameworkUseCase;
import com.cead.creativedirection.domain.CreativeCatalog;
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
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GetCreativeFrameworkLambdaHandlerTest {

    private static final String VALID_BODY = "{\"sector\":\"CYBERSECURITY\",\"channel\":\"LINKEDIN\"}";

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-18T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker = new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final CreativeCatalog catalog = CreativeCatalog.loadDefault();
    private final GetCreativeFrameworkUseCase useCase = new GetCreativeFrameworkUseCase(catalog);
    private final GetCreativeFrameworkLambdaHandler handler =
            new GetCreativeFrameworkLambdaHandler(useCase, entitlementChecker, usageChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void missingEntitlementReturns403AndDoesNotReserveUsage() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
        assertThat(usageCounters.getUsed(userId, "CREATIVE_DIRECTION", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void usageLimitExceededReturns429() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "CREATIVE_DIRECTION", EntitlementStatus.ACTIVE));
        UsageChecker oneCallLimit = new UsageChecker(new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(1), new FixedUsagePeriodProvider());
        var tight = new GetCreativeFrameworkLambdaHandler(useCase, entitlementChecker, oneCallLimit, audit, clock);

        tight.handleRequest(eventFor(userId.value(), VALID_BODY), null);
        APIGatewayProxyResponseEvent second = tight.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(second.getStatusCode()).isEqualTo(429);
        assertThat(second.getBody()).contains("USAGE_LIMIT_EXCEEDED");
    }

    @Test
    void malformedBodyReturns400AndReleasesTheReservation() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "CREATIVE_DIRECTION", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "not-json"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(usageCounters.getUsed(userId, "CREATIVE_DIRECTION", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void missingSectorReturns400ValidationErrorNotAnInternalError() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "CREATIVE_DIRECTION", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"channel\":\"LINKEDIN\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("VALIDATION_ERROR");
    }

    @Test
    void successfulCallConsumesExactlyOneUnitOfUsageAndReturnsTheFramework() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "CREATIVE_DIRECTION", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"sector\":\"CYBERSECURITY\"")
                .contains("\"requiredCapability\":\"IMAGE_GENERATION_OR_DESIGN_TOOL\"");
        assertThat(usageCounters.getUsed(userId, "CREATIVE_DIRECTION", "TEST-PERIOD-1")).isEqualTo(1);
        assertThat(audit.records().get(0).action()).isEqualTo("get_creative_framework");
        assertThat(audit.records().get(0).success()).isTrue();
    }

    @Test
    void responseIncludesTheStructuredCapabilityFallbackContractNotJustRequiredCapability() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "CREATIVE_DIRECTION", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"capabilityFallback\"")
                .contains("\"whenUnavailable\":\"INFORM_USER_AND_STOP_GENERATION\"")
                .contains("\"allowFakeGeneration\":false")
                .contains("\"allowTextOnlySubstituteAsFinalAsset\":false");
    }

    @Test
    void explicitUserChoicesRoundTripUnchangedThroughTheFullHandler() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "CREATIVE_DIRECTION", EntitlementStatus.ACTIVE));
        String body = "{\"sector\":\"HEALTH\",\"channel\":\"WEB\",\"userExplicitChoices\":{\"colors\":[\"#112233\"],\"fonts\":[\"Futura\"]}}";

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), body), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"userChoicesToPreserve\"").contains("#112233").contains("Futura");
    }
}
