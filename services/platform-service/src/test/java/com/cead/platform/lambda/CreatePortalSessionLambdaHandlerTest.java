package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.billing.AllowedRedirectOrigins;
import com.cead.platform.application.billing.CreatePortalSessionUseCase;
import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FakeStripeGateway;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemorySubscriptionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CreatePortalSessionLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final FakeStripeGateway stripeGateway = new FakeStripeGateway();
    private final CreatePortalSessionUseCase useCase =
            new CreatePortalSessionUseCase(subscriptions, stripeGateway, new AllowedRedirectOrigins(Set.of("https://app")));
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final CreatePortalSessionLambdaHandler handler = new CreatePortalSessionLambdaHandler(useCase, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void returnsAPortalUrlForAnExistingCustomer() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_1", "sub_1", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), null, clock.instant()));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"returnUrl\":\"https://app/account\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"portalUrl\"");
        assertThat(audit.records()).hasSize(1);
    }

    @Test
    void noExistingCustomerReturns409() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"returnUrl\":\"https://app/account\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(409);
    }
}
