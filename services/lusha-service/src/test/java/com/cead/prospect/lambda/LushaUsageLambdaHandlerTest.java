package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.prospect.application.lusha.saas.GetLushaCreditUsageUseCase;
import com.cead.prospect.domain.model.lusha.CreditScope;
import com.cead.prospect.support.StubLushaClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LushaUsageLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final StubLushaClient lushaClient = new StubLushaClient();
    private final GetLushaCreditUsageUseCase useCase = new GetLushaCreditUsageUseCase(lushaClient);
    private final LushaUsageLambdaHandler handler = new LushaUsageLambdaHandler(useCase, entitlementChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext);
    }

    @Test
    void protectedRouteRequiresAnAuthenticatedUserId() {
        // No requestContext.authorizer.userId at all - should be unreachable once the
        // TokenAuthorizer is attached to this route (LushaAuthorizerContext fails loudly rather
        // than silently proceeding with no known caller); the handler's own broad RuntimeException
        // catch maps that failure to a safe 500, exactly like Mailchimp/Gmail's handlers do for the
        // same scenario - it never falls through to executing the request unauthenticated.
        APIGatewayProxyRequestEvent noAuthorizer =
                new APIGatewayProxyRequestEvent().withRequestContext(new APIGatewayProxyRequestEvent.ProxyRequestContext());

        APIGatewayProxyResponseEvent response = handler.handleRequest(noAuthorizer, null);

        assertThat(response.getStatusCode()).isEqualTo(500);
        assertThat(lushaClient.creditUsageCalls).isZero();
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
    void returnsLiveProviderCreditFieldsAndNeverInventsACreditScope() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        lushaClient.withCreditsTotal(14411L).withCreditsAvailable(948).withCreditScope(CreditScope.UNKNOWN);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value()), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"provider\":\"LUSHA\"")
                .contains("\"creditsTotal\":14411")
                .contains("\"creditsAvailable\":948")
                .contains("\"creditScope\":\"UNKNOWN\"")
                .doesNotContain("\"usage\""); // not metered against aloApp's own quota
        assertThat(audit.records().get(0).success()).isTrue();
        assertThat(audit.records().get(0).action()).isEqualTo("get_credit_usage");
    }

    @Test
    void neverCreatesADynamoDbCreditLedger_onlyCallsTheProviderClient() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));

        handler.handleRequest(eventFor(userId.value()), null);
        handler.handleRequest(eventFor(userId.value()), null);

        assertThat(lushaClient.creditUsageCalls).isEqualTo(2); // fresh every call, never cached
    }
}
