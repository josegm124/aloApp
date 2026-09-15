package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.billing.GetSubscriptionStatusUseCase;
import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemorySubscriptionRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GetSubscriptionStatusLambdaHandlerTest {

    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final GetSubscriptionStatusUseCase useCase = new GetSubscriptionStatusUseCase(subscriptions, entitlements);
    private final GetSubscriptionStatusLambdaHandler handler = new GetSubscriptionStatusLambdaHandler(useCase);

    private APIGatewayProxyRequestEvent eventFor(String userId) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext);
    }

    @Test
    void aUserWithNoSubscriptionGetsStatusNoneAndAllEntitlementsInactive() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value()), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"NONE\"").contains("\"MAILCHIMP\":\"INACTIVE\"");
    }

    @Test
    void anActiveSubscriberSeesTheirRealStatus() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_1", "sub_1", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), Instant.parse("2026-10-01T00:00:00Z"), Instant.now()));
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value()), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"ACTIVE\"").contains("\"MAILCHIMP\":\"ACTIVE\"");
    }
}
