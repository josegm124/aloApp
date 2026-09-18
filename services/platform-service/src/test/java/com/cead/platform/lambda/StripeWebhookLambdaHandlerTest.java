package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.billing.ProcessStripeWebhookUseCase;
import com.cead.platform.application.billing.StripeGateway;
import com.cead.platform.application.billing.StripeProductCatalog;
import com.cead.platform.infrastructure.billing.StripeApiGateway;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryStripeEventRepository;
import com.cead.platform.support.InMemorySubscriptionRepository;
import com.stripe.StripeClient;
import com.stripe.net.Webhook;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StripeWebhookLambdaHandlerTest {

    private static final String WEBHOOK_SECRET = "whsec_test_never_real";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);

    // The real gateway, not a fake - signature verification is the exact security property this
    // test class exists to exercise, and it's pure local HMAC/JSON work, no network call, so this
    // is just as fast and isolated as a fake would be (see StripeApiGatewayTest, same technique).
    private final StripeGateway stripeGateway = new StripeApiGateway(new StripeClient("sk_test_not_a_real_key_never_called_over_network"));
    private final InMemoryStripeEventRepository stripeEvents = new InMemoryStripeEventRepository();
    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final StripeProductCatalog catalog =
            new StripeProductCatalog(
                    "price_mailchimp", "price_lusha", "price_gmail", "price_meeting", "price_bundle", "price_gcp_terraform", "price_creative_direction");
    private final ProcessStripeWebhookUseCase useCase =
            new ProcessStripeWebhookUseCase(stripeGateway, stripeEvents, subscriptions, entitlements, catalog, audit, CLOCK);
    private final StripeWebhookLambdaHandler handler = new StripeWebhookLambdaHandler(useCase, WEBHOOK_SECRET);

    private static final String PAYLOAD =
            """
            {"id": "evt_1", "object": "event", "api_version": "2026-08-26.dahlia", "type": "customer.created", "data": {"object": {"id": "cus_1", "object": "customer"}}}""";

    @Test
    void aCorrectlySignedWebhookIsAccepted() throws Exception {
        String signature = Webhook.Signature.generateSignatureHeader(PAYLOAD, WEBHOOK_SECRET);
        APIGatewayProxyRequestEvent event =
                new APIGatewayProxyRequestEvent().withBody(PAYLOAD).withHeaders(Map.of("Stripe-Signature", signature));

        APIGatewayProxyResponseEvent response = handler.handleRequest(event, null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"received\":true");
    }

    @Test
    void headerLookupIsCaseInsensitive() throws Exception {
        String signature = Webhook.Signature.generateSignatureHeader(PAYLOAD, WEBHOOK_SECRET);
        APIGatewayProxyRequestEvent event =
                new APIGatewayProxyRequestEvent().withBody(PAYLOAD).withHeaders(Map.of("stripe-signature", signature));

        APIGatewayProxyResponseEvent response = handler.handleRequest(event, null);

        assertThat(response.getStatusCode()).isEqualTo(200);
    }

    @Test
    void aBase64EncodedBodyIsDecodedBeforeVerification() throws Exception {
        String signature = Webhook.Signature.generateSignatureHeader(PAYLOAD, WEBHOOK_SECRET);
        String encoded = Base64.getEncoder().encodeToString(PAYLOAD.getBytes(StandardCharsets.UTF_8));
        APIGatewayProxyRequestEvent event =
                new APIGatewayProxyRequestEvent()
                        .withBody(encoded)
                        .withIsBase64Encoded(true)
                        .withHeaders(Map.of("Stripe-Signature", signature));

        APIGatewayProxyResponseEvent response = handler.handleRequest(event, null);

        assertThat(response.getStatusCode()).isEqualTo(200);
    }

    @Test
    void missingSignatureHeaderIsRejected() {
        APIGatewayProxyRequestEvent event = new APIGatewayProxyRequestEvent().withBody(PAYLOAD).withHeaders(Map.of());

        APIGatewayProxyResponseEvent response = handler.handleRequest(event, null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("MISSING_SIGNATURE");
    }

    @Test
    void aTamperedPayloadIsRejected() throws Exception {
        String signature = Webhook.Signature.generateSignatureHeader(PAYLOAD, WEBHOOK_SECRET);
        String tampered = PAYLOAD.replace("evt_1", "evt_tampered");
        APIGatewayProxyRequestEvent event =
                new APIGatewayProxyRequestEvent().withBody(tampered).withHeaders(Map.of("Stripe-Signature", signature));

        APIGatewayProxyResponseEvent response = handler.handleRequest(event, null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("INVALID_WEBHOOK_SIGNATURE");
    }

    @Test
    void aDuplicateEventIsStillA200SoStripeDoesNotKeepRetrying() throws Exception {
        String signature = Webhook.Signature.generateSignatureHeader(PAYLOAD, WEBHOOK_SECRET);
        APIGatewayProxyRequestEvent event =
                new APIGatewayProxyRequestEvent().withBody(PAYLOAD).withHeaders(Map.of("Stripe-Signature", signature));

        handler.handleRequest(event, null);
        APIGatewayProxyResponseEvent second = handler.handleRequest(event, null);

        assertThat(second.getStatusCode()).isEqualTo(200);
    }
}
