package com.cead.gcpterraform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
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

class GetSupportedGcpServicesLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-18T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final GcpServiceCatalog catalog = GcpServiceCatalog.loadDefault();
    private final GetSupportedGcpServicesLambdaHandler handler =
            new GetSupportedGcpServicesLambdaHandler(catalog, entitlementChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext);
    }

    @Test
    void protectedRouteRequiresAnAuthenticatedUserId() {
        APIGatewayProxyRequestEvent noAuthorizer =
                new APIGatewayProxyRequestEvent().withRequestContext(new APIGatewayProxyRequestEvent.ProxyRequestContext());

        APIGatewayProxyResponseEvent response = handler.handleRequest(noAuthorizer, null);

        assertThat(response.getStatusCode()).isEqualTo(500);
    }

    @Test
    void missingEntitlementReturns403AndIsAudited() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value()), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).success()).isFalse();
    }

    @Test
    void returnsTheFullCatalogAndIsNeverUsageMetered() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value()), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"catalogVersion\":\"v1\"")
                .contains("\"storage.bucket\"")
                .contains("\"compute.instance\"")
                .doesNotContain("\"usage\""); // this route is entitlement-gated only, never metered
        assertThat(audit.records().get(0).success()).isTrue();
        assertThat(audit.records().get(0).action()).isEqualTo("get_supported_gcp_services");
    }
}
