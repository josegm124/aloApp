package com.cead.platform.infrastructure.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.billing.InvalidWebhookSignatureException;
import com.stripe.StripeClient;
import com.stripe.model.Event;
import com.stripe.net.Webhook;
import org.junit.jupiter.api.Test;

/**
 * Pure-local signature verification (HMAC-SHA256 over the payload) - no network call, so this
 * exercises the real class against a real generated signature rather than a fake (security.md:
 * always verify before processing).
 */
class StripeApiGatewayTest {

    private static final String WEBHOOK_SECRET = "whsec_test_secret_never_a_real_key";
    private static final String PAYLOAD =
            """
            {"id": "evt_1", "object": "event", "type": "customer.created", "data": {"object": {"id": "cus_1", "object": "customer"}}}""";

    private final StripeApiGateway gateway = new StripeApiGateway(new StripeClient("sk_test_not_a_real_key_never_called_over_network"));

    @Test
    void aCorrectlySignedPayloadVerifiesAndParsesIntoTheRealEvent() throws Exception {
        String signature = Webhook.Signature.generateSignatureHeader(PAYLOAD, WEBHOOK_SECRET);

        Event event = gateway.verifyAndParseWebhook(PAYLOAD, signature, WEBHOOK_SECRET);

        assertThat(event.getId()).isEqualTo("evt_1");
        assertThat(event.getType()).isEqualTo("customer.created");
    }

    @Test
    void aTamperedPayloadIsRejectedRatherThanProcessed() throws Exception {
        String signature = Webhook.Signature.generateSignatureHeader(PAYLOAD, WEBHOOK_SECRET);
        String tamperedPayload = PAYLOAD.replace("evt_1", "evt_attacker_controlled");

        assertThatThrownBy(() -> gateway.verifyAndParseWebhook(tamperedPayload, signature, WEBHOOK_SECRET))
                .isInstanceOf(InvalidWebhookSignatureException.class);
    }

    @Test
    void theWrongSigningSecretIsRejected() throws Exception {
        String signature = Webhook.Signature.generateSignatureHeader(PAYLOAD, "whsec_a_totally_different_secret");

        assertThatThrownBy(() -> gateway.verifyAndParseWebhook(PAYLOAD, signature, WEBHOOK_SECRET))
                .isInstanceOf(InvalidWebhookSignatureException.class);
    }
}
