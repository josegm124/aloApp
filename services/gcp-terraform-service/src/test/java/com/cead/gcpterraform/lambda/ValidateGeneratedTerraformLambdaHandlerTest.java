package com.cead.gcpterraform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gcpterraform.application.ValidateGeneratedTerraformUseCase;
import com.cead.gcpterraform.domain.GcpServiceCatalog;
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

class ValidateGeneratedTerraformLambdaHandlerTest {

    private static final String VALID_BUCKET_TF_BODY =
            "{\"terraformFiles\":{\"bucket.tf\":\"resource \\\"google_storage_bucket\\\" \\\"assets\\\" {\\n  name = \\\"acme-assets\\\"\\n}\\n\"},"
                    + "\"matchedServices\":[\"storage.bucket\"],"
                    + "\"confirmedValues\":{\"common.project_id\":\"acme-prod\",\"common.region\":\"us-central1\","
                    + "\"common.environment\":\"prod\",\"common.naming_prefix\":\"acme\",\"storage.bucket_name\":\"acme-assets\"}}";

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-18T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker = new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final GcpServiceCatalog catalog = GcpServiceCatalog.loadDefault();
    private final ValidateGeneratedTerraformUseCase useCase = new ValidateGeneratedTerraformUseCase(catalog);
    private final ValidateGeneratedTerraformLambdaHandler handler =
            new ValidateGeneratedTerraformLambdaHandler(useCase, entitlementChecker, usageChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void missingEntitlementReturns403AndDoesNotReserveUsage() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BUCKET_TF_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(usageCounters.getUsed(userId, "GCP_TERRAFORM", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void usageLimitExceededReturns429() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));
        UsageChecker oneCallLimit = new UsageChecker(new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(1), new FixedUsagePeriodProvider());
        var tight = new ValidateGeneratedTerraformLambdaHandler(useCase, entitlementChecker, oneCallLimit, audit, clock);

        tight.handleRequest(eventFor(userId.value(), VALID_BUCKET_TF_BODY), null);
        APIGatewayProxyResponseEvent second = tight.handleRequest(eventFor(userId.value(), VALID_BUCKET_TF_BODY), null);

        assertThat(second.getStatusCode()).isEqualTo(429);
        assertThat(second.getBody()).contains("USAGE_LIMIT_EXCEEDED");
    }

    @Test
    void malformedBodyReturns400AndReleasesTheReservation() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "not-json"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(usageCounters.getUsed(userId, "GCP_TERRAFORM", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void validTerraformConsumesExactlyOneUnitOfUsageAndReturnsValid() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BUCKET_TF_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"VALID\"").contains("\"canDeliverToUser\":true");
        assertThat(usageCounters.getUsed(userId, "GCP_TERRAFORM", "TEST-PERIOD-1")).isEqualTo(1);
        assertThat(audit.records().get(0).action()).isEqualTo("validate_generated_terraform");
    }

    @Test
    void invalidTerraformStillConsumesUsage_theValidationRanSuccessfullyEvenThoughItFoundProblems() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor(userId.value(), "{\"terraformFiles\":{},\"matchedServices\":[],\"confirmedValues\":{}}"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"INVALID\"");
        assertThat(usageCounters.getUsed(userId, "GCP_TERRAFORM", "TEST-PERIOD-1")).isEqualTo(1);
    }
}
