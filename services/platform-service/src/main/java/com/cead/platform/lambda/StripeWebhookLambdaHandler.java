package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.billing.ProcessStripeWebhookUseCase;
import com.cead.platform.domain.billing.InvalidWebhookSignatureException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * {@code POST /billing/webhook} - deliberately <b>public</b>, like F004's Gmail OAuth callback:
 * Stripe cannot send a Bearer token, so authenticity comes entirely from
 * {@link ProcessStripeWebhookUseCase}'s signature verification instead (security.md: verify
 * before processing, always). The request body is passed through byte-for-byte, un-reformatted -
 * signature verification is an HMAC over the exact raw payload Stripe sent, so any
 * reserialization here would break it.
 *
 * <p>Returns 200 for anything the use case handled without throwing (including a gracefully-
 * ignored unrecognized event type or duplicate delivery - Stripe should not retry those), 400 for
 * an invalid signature (never processed, and retrying wouldn't fix a bad signature), and whatever
 * {@link LambdaResponses#mapException} maps an unexpected failure to otherwise (502 for a Stripe
 * API failure encountered while processing, which IS worth Stripe retrying).
 */
public class StripeWebhookLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final ProcessStripeWebhookUseCase useCase;
    private final String webhookSigningSecret;

    public StripeWebhookLambdaHandler() {
        this(new PlatformDependencies());
    }

    private StripeWebhookLambdaHandler(PlatformDependencies dependencies) {
        this(dependencies.processStripeWebhookUseCase, dependencies.stripeWebhookSigningSecret);
    }

    StripeWebhookLambdaHandler(ProcessStripeWebhookUseCase useCase, String webhookSigningSecret) {
        this.useCase = useCase;
        this.webhookSigningSecret = webhookSigningSecret;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        try {
            String payload = rawBody(event);
            String signatureHeader = header(event, "Stripe-Signature");
            if (signatureHeader == null) {
                return LambdaResponses.error(400, "MISSING_SIGNATURE", "Stripe-Signature header is required.");
            }

            useCase.execute(payload, signatureHeader, webhookSigningSecret);
            return LambdaResponses.ok(Map.of("received", true));
        } catch (InvalidWebhookSignatureException e) {
            return LambdaResponses.mapException(e);
        } catch (RuntimeException e) {
            return LambdaResponses.mapException(e);
        }
    }

    private static String rawBody(APIGatewayProxyRequestEvent event) {
        String body = event.getBody();
        if (body == null) {
            return "";
        }
        return Boolean.TRUE.equals(event.getIsBase64Encoded()) ? new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8) : body;
    }

    private static String header(APIGatewayProxyRequestEvent event, String name) {
        if (event.getHeaders() == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : event.getHeaders().entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }
}
