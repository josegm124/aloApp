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
import com.cead.prospect.application.lusha.saas.QuoteContactRevealUseCase;
import com.cead.prospect.support.StubLushaClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LushaRevealQuoteLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final StubLushaClient lushaClient = new StubLushaClient();
    private final QuoteContactRevealUseCase useCase = new QuoteContactRevealUseCase(lushaClient);
    private final LushaRevealQuoteLambdaHandler handler = new LushaRevealQuoteLambdaHandler(useCase, entitlementChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void missingEntitlementReturns403() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor(userId.value(), "{\"contacts\":[],\"requestedFields\":[\"EMAILS\"]}"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
    }

    @Test
    void estimatesOnlyTheRequestedFieldsAndNeverPerformsAReveal() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        lushaClient.withCreditsAvailable(1000);
        String body =
                """
                {"contacts":[{"contactId":"c1","canReveal":[{"field":"EMAILS","credits":1},{"field":"PHONES","credits":5}]}],
                 "requestedFields":["EMAILS"]}""";

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), body), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"estimatedCredits\":1") // data.estimatedCredits - not 6
                .contains("\"requiresConfirmation\":true")
                .contains("\"creditsAvailable\":1000")
                .doesNotContain("\"usage\""); // not metered against aloApp's own quota
        assertThat(lushaClient.enrichCalls).isEmpty();
    }

    @Test
    void neverInventsACreditScope() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        String body = "{\"contacts\":[{\"contactId\":\"c1\",\"canReveal\":[{\"field\":\"EMAILS\",\"credits\":1}]}],\"requestedFields\":[\"EMAILS\"]}";

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), body), null);

        assertThat(response.getBody()).contains("\"creditScope\":\"UNKNOWN\"");
    }

    @Test
    void anUnrecognizedRequestedFieldIsAValidationErrorNotASilentZero() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        String body = "{\"contacts\":[{\"contactId\":\"c1\",\"canReveal\":[]}],\"requestedFields\":[\"EMAIL\"]}"; // typo, not EMAILS

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), body), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("VALIDATION_ERROR");
    }
}
