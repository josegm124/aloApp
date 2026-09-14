package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.setup.CreateIntegrationSetupSessionUseCase;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemorySetupSessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CreateIntegrationSetupSessionLambdaHandlerTest {

    private static final String SETUP_BASE_URL = "https://api.example.com/prod/integrations";

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final InMemorySetupSessionRepository sessions = new InMemorySetupSessionRepository(clock);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final CreateIntegrationSetupSessionUseCase useCase =
            new CreateIntegrationSetupSessionUseCase(sessions, new EntitlementChecker(entitlements), clock);
    private final CreateIntegrationSetupSessionLambdaHandler handler =
            new CreateIntegrationSetupSessionLambdaHandler(useCase, audit, clock, SETUP_BASE_URL);

    private APIGatewayProxyRequestEvent eventFor(String userId, String provider) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent()
                .withRequestContext(requestContext)
                .withPathParameters(Map.of("provider", provider));
    }

    @Test
    void protectedRouteRequiresAnAuthenticatedUserId() {
        APIGatewayProxyRequestEvent noAuthorizer =
                new APIGatewayProxyRequestEvent()
                        .withRequestContext(new APIGatewayProxyRequestEvent.ProxyRequestContext())
                        .withPathParameters(Map.of("provider", "mailchimp"));

        APIGatewayProxyResponseEvent response = handler.handleRequest(noAuthorizer, null);

        // AuthorizerContext's IllegalStateException isn't one of LambdaResponses.mapException's
        // named cases, so it falls through to that method's own default (400 VALIDATION_ERROR) -
        // the same fallback RegisterLambdaHandler's malformed-body path already relies on.
        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(audit.records()).isEmpty(); // userId never resolved, nothing to attribute
    }

    @Test
    void missingEntitlementReturns403AndIsAudited() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "mailchimp"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).success()).isFalse();
    }

    @Test
    void unsupportedProviderReturns400() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "gmail"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("UNSUPPORTED_PROVIDER");
    }

    @Test
    void authenticatedEntitledUserGetsAWorkingSetupUrlAndIsAudited() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "lusha"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"setupUrl\"").contains(SETUP_BASE_URL + "/lusha/setup/");
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).success()).isTrue();
        assertThat(audit.records().get(0).action()).isEqualTo("create_setup_session");
    }
}
