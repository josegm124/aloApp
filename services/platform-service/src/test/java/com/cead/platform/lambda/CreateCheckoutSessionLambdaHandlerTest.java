package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.billing.AllowedRedirectOrigins;
import com.cead.platform.application.billing.CreateCheckoutSessionUseCase;
import com.cead.platform.application.billing.StripeProductCatalog;
import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FakeStripeGateway;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemorySubscriptionRepository;
import com.cead.platform.support.InMemoryUserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CreateCheckoutSessionLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final FakeStripeGateway stripeGateway = new FakeStripeGateway();
    private final StripeProductCatalog catalog =
            new StripeProductCatalog(
                    "price_mailchimp", "price_lusha", "price_gmail", "price_meeting", "price_bundle", "price_gcp_terraform", "price_creative_direction");
    private final CreateCheckoutSessionUseCase useCase =
            new CreateCheckoutSessionUseCase(subscriptions, stripeGateway, catalog, new AllowedRedirectOrigins(Set.of("https://a")), clock);
    private final InMemoryUserRepository users = new InMemoryUserRepository();
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final CreateCheckoutSessionLambdaHandler handler = new CreateCheckoutSessionLambdaHandler(useCase, users, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void authenticatedUserGetsAWorkingCheckoutUrl() {
        UserId userId = UserId.generate();
        users.save(new User(userId, "user@example.com", "hash", "Test User", clock.instant()));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor(userId.value(), "{\"product\":\"mailchimp\",\"successUrl\":\"https://a/s\",\"cancelUrl\":\"https://a/c\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"checkoutUrl\"").contains("https://checkout.stripe.com/");
        assertThat(stripeGateway.checkoutCalls()).hasSize(1);
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).success()).isTrue();
    }

    @Test
    void unsupportedProductReturns400AndNeverCallsStripe() {
        UserId userId = UserId.generate();
        users.save(new User(userId, "user@example.com", "hash", "Test User", clock.instant()));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor(userId.value(), "{\"product\":\"enterprise\",\"successUrl\":\"https://a/s\",\"cancelUrl\":\"https://a/c\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("UNSUPPORTED_PRODUCT");
        assertThat(stripeGateway.checkoutCalls()).isEmpty();
    }

    @Test
    void protectedRouteRequiresAnAuthenticatedUserId() {
        APIGatewayProxyRequestEvent noAuthorizer =
                new APIGatewayProxyRequestEvent()
                        .withRequestContext(new APIGatewayProxyRequestEvent.ProxyRequestContext())
                        .withBody("{\"product\":\"mailchimp\"}");

        APIGatewayProxyResponseEvent response = handler.handleRequest(noAuthorizer, null);

        assertThat(response.getStatusCode()).isEqualTo(400); // AuthorizerContext's IllegalStateException falls to the default mapping
        assertThat(audit.records()).isEmpty();
    }
}
