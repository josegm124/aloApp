package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.PlatformErrorResponse;
import com.cead.platform.domain.billing.BillingProductNotSupportedException;
import com.cead.platform.domain.billing.InvalidProductChangeException;
import com.cead.platform.domain.billing.InvalidRedirectUrlException;
import com.cead.platform.domain.billing.InvalidWebhookSignatureException;
import com.cead.platform.domain.billing.StripeApiException;
import com.cead.platform.domain.billing.SubscriptionAlreadyExistsException;
import com.cead.platform.domain.billing.SubscriptionNotFoundException;
import com.cead.platform.domain.entitlement.EntitlementDeniedException;
import com.cead.platform.domain.setup.UnsupportedSetupProviderException;
import com.cead.platform.domain.token.InvalidAccessTokenException;
import com.cead.platform.domain.token.InvalidRefreshTokenException;
import com.cead.platform.domain.user.DuplicateEmailException;
import com.cead.platform.domain.user.InvalidCredentialsException;
import java.util.Map;

/** Mirrors {@code PlatformExceptionHandler}'s HTTP status/code mapping for the Lambda proxy path. */
final class LambdaResponses {

    private LambdaResponses() {}

    // Web V1's aloapp-web is the first real browser client this API has ever had - every earlier
    // caller (curl, MCP adapters) never triggered browser CORS enforcement, so this was invisible
    // until now. "*" is fine at this DEV/no-real-traffic stage (CORS is a browser-side read
    // restriction, not an auth boundary - the JWT Authorizer is what actually protects these
    // routes); the separate open-redirect risk on returnUrl/successUrl/cancelUrl is closed by
    // AllowedRedirectOrigins, not by this CORS header.
    private static final Map<String, String> CORS_HEADERS = Map.of("Access-Control-Allow-Origin", "*");

    static APIGatewayProxyResponseEvent ok(Object body) {
        return json(200, body);
    }

    static APIGatewayProxyResponseEvent created(Object body) {
        return json(201, body);
    }

    static APIGatewayProxyResponseEvent noContent() {
        return new APIGatewayProxyResponseEvent().withStatusCode(204).withHeaders(CORS_HEADERS);
    }

    /** The Stage 4 setup page is rendered HTML for a real browser, not the JSON envelope every other route uses. */
    static APIGatewayProxyResponseEvent html(int status, String body) {
        return new APIGatewayProxyResponseEvent()
                .withStatusCode(status)
                .withHeaders(Map.of("Content-Type", "text/html; charset=utf-8", "Access-Control-Allow-Origin", "*"))
                .withBody(body);
    }

    static APIGatewayProxyResponseEvent error(int status, String code, String message) {
        return json(status, new PlatformErrorResponse(code, message));
    }

    static APIGatewayProxyResponseEvent mapException(RuntimeException e) {
        if (e instanceof DuplicateEmailException) {
            return error(409, "DUPLICATE_EMAIL", e.getMessage());
        }
        if (e instanceof InvalidCredentialsException) {
            return error(401, "INVALID_CREDENTIALS", e.getMessage());
        }
        if (e instanceof InvalidAccessTokenException ex) {
            return error(401, "INVALID_ACCESS_TOKEN_" + ex.reason(), e.getMessage());
        }
        if (e instanceof InvalidRefreshTokenException ex) {
            return error(401, "INVALID_REFRESH_TOKEN_" + ex.reason(), e.getMessage());
        }
        if (e instanceof EntitlementDeniedException ex) {
            return error(403, "ENTITLEMENT_DENIED", "No active " + ex.product() + " entitlement for this account.");
        }
        if (e instanceof UnsupportedSetupProviderException) {
            return error(400, "UNSUPPORTED_PROVIDER", e.getMessage());
        }
        if (e instanceof BillingProductNotSupportedException) {
            return error(400, "UNSUPPORTED_PRODUCT", e.getMessage());
        }
        if (e instanceof SubscriptionAlreadyExistsException) {
            return error(409, "SUBSCRIPTION_ALREADY_EXISTS", e.getMessage());
        }
        if (e instanceof SubscriptionNotFoundException) {
            return error(409, "SUBSCRIPTION_NOT_FOUND", e.getMessage());
        }
        if (e instanceof InvalidProductChangeException) {
            return error(409, "INVALID_PRODUCT_CHANGE", e.getMessage());
        }
        if (e instanceof InvalidRedirectUrlException) {
            return error(400, "INVALID_REDIRECT_URL", e.getMessage());
        }
        if (e instanceof InvalidWebhookSignatureException) {
            return error(400, "INVALID_WEBHOOK_SIGNATURE", "Webhook signature verification failed.");
        }
        if (e instanceof StripeApiException) {
            // A real Stripe API call failed (network, or Stripe's own error) - 502 so Stripe's own
            // webhook retry logic kicks in when this happens inside webhook processing, and so a
            // client-facing checkout/portal/manage call is distinguishable from a validation error.
            return error(502, "STRIPE_API_ERROR", "Stripe could not complete this request.");
        }
        return error(400, "VALIDATION_ERROR", "Request could not be processed.");
    }

    /**
     * The same machine-readable code {@link #mapException} puts in the response body, for the
     * audit trail (release hardening) - kept intentionally independent of {@link #mapException}'s
     * own if-chain (rather than refactoring that well-tested method to return it) to avoid any
     * risk of changing its existing response-building behavior.
     */
    static String errorCodeFor(RuntimeException e) {
        if (e instanceof DuplicateEmailException) {
            return "DUPLICATE_EMAIL";
        }
        if (e instanceof InvalidCredentialsException) {
            return "INVALID_CREDENTIALS";
        }
        if (e instanceof InvalidAccessTokenException ex) {
            return "INVALID_ACCESS_TOKEN_" + ex.reason();
        }
        if (e instanceof InvalidRefreshTokenException ex) {
            return "INVALID_REFRESH_TOKEN_" + ex.reason();
        }
        if (e instanceof EntitlementDeniedException) {
            return "ENTITLEMENT_DENIED";
        }
        if (e instanceof UnsupportedSetupProviderException) {
            return "UNSUPPORTED_PROVIDER";
        }
        if (e instanceof BillingProductNotSupportedException) {
            return "UNSUPPORTED_PRODUCT";
        }
        if (e instanceof SubscriptionAlreadyExistsException) {
            return "SUBSCRIPTION_ALREADY_EXISTS";
        }
        if (e instanceof SubscriptionNotFoundException) {
            return "SUBSCRIPTION_NOT_FOUND";
        }
        if (e instanceof InvalidProductChangeException) {
            return "INVALID_PRODUCT_CHANGE";
        }
        if (e instanceof InvalidRedirectUrlException) {
            return "INVALID_REDIRECT_URL";
        }
        if (e instanceof InvalidWebhookSignatureException) {
            return "INVALID_WEBHOOK_SIGNATURE";
        }
        if (e instanceof StripeApiException) {
            return "STRIPE_API_ERROR";
        }
        return "VALIDATION_ERROR";
    }

    private static APIGatewayProxyResponseEvent json(int status, Object body) {
        try {
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(status)
                    .withHeaders(Map.of("Content-Type", "application/json", "Access-Control-Allow-Origin", "*"))
                    .withBody(LambdaJson.MAPPER.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize Lambda response", e);
        }
    }
}
