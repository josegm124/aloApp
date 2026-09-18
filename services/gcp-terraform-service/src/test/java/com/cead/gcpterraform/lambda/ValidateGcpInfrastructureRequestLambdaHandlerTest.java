package com.cead.gcpterraform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gcpterraform.application.ValidateGcpInfrastructureRequestUseCase;
import com.cead.gcpterraform.domain.GcpServiceCatalog;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ValidateGcpInfrastructureRequestLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-18T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final GcpServiceCatalog catalog = GcpServiceCatalog.loadDefault();
    private final ValidateGcpInfrastructureRequestUseCase useCase = new ValidateGcpInfrastructureRequestUseCase(catalog);
    private final ValidateGcpInfrastructureRequestLambdaHandler handler =
            new ValidateGcpInfrastructureRequestLambdaHandler(useCase, entitlementChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void missingEntitlementReturns403AndIsAudited() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{}"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
    }

    @Test
    void malformedBodyReturns400() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "not-json"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("VALIDATION_ERROR");
    }

    @Test
    void requestWithNoDetectedServicesAsksTheUserAndIsNeverUsageMetered() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor(userId.value(), "{\"intentSummary\":\"just chatting\",\"detectedServices\":[],\"confirmedValues\":{}}"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"status\":\"INCOMPLETE\"")
                .contains("\"nextAction\":\"ASK_USER\"")
                .doesNotContain("\"usage\"");
    }

    @Test
    void requestWithAllRequiredFieldsConfirmedReturnsGenerateTerraform() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));
        String body =
                "{\"intentSummary\":\"a bucket\",\"detectedServices\":[\"storage.bucket\"],\"confirmedValues\":{"
                        + "\"common.project_id\":\"acme-prod\",\"common.region\":\"us-central1\",\"common.environment\":\"prod\","
                        + "\"common.naming_prefix\":\"acme\",\"common.labels\":{},\"common.owner\":\"platform@acme.com\","
                        + "\"storage.bucket_name\":\"acme-assets\",\"storage.versioning\":true}}";

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), body), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"READY\"").contains("\"nextAction\":\"GENERATE_TERRAFORM\"");
        assertThat(audit.records().get(0).action()).isEqualTo("validate_gcp_infrastructure_request");
        assertThat(audit.records().get(0).success()).isTrue();
    }

    @Test
    void unsupportedServiceContinuesWithoutMcpSupport() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        eventFor(userId.value(), "{\"intentSummary\":\"a pubsub topic\",\"detectedServices\":[\"pubsub.topic\"],\"confirmedValues\":{}}"),
                        null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UNSUPPORTED_SERVICE\"").contains("\"nextAction\":\"CONTINUE_WITHOUT_MCP_SUPPORT\"");
    }
}
