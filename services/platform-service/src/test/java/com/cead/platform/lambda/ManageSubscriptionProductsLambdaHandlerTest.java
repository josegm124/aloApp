package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.billing.ManageSubscriptionProductsUseCase;
import com.cead.platform.application.billing.StripeProductCatalog;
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

class ManageSubscriptionProductsLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final FakeStripeGateway stripeGateway = new FakeStripeGateway();
    private final StripeProductCatalog catalog =
            new StripeProductCatalog(
                    "price_mailchimp", "price_lusha", "price_gmail", "price_meeting", "price_bundle", "price_gcp_terraform", "price_creative_direction");
    private final ManageSubscriptionProductsUseCase useCase = new ManageSubscriptionProductsUseCase(subscriptions, stripeGateway, catalog);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final ManageSubscriptionProductsLambdaHandler handler = new ManageSubscriptionProductsLambdaHandler(useCase, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void addingAProductReconcilesTheStripeSubscription() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_1", "sub_1", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), null, clock.instant()));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"product\":\"lusha\",\"action\":\"add\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(stripeGateway.currentItemsFor("sub_1")).containsExactlyInAnyOrder("price_mailchimp", "price_lusha");
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).action()).isEqualTo("manage_products_add");
    }

    @Test
    void invalidActionIsRejected() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_1", "sub_1", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), null, clock.instant()));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"product\":\"lusha\",\"action\":\"upgrade\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
    }

    @Test
    void managingProductsWithoutAnExistingSubscriptionReturns409() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"product\":\"mailchimp\",\"action\":\"add\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(response.getBody()).contains("SUBSCRIPTION_NOT_FOUND");
    }
}
