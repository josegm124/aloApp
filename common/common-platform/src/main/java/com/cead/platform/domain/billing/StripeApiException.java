package com.cead.platform.domain.billing;

/** Wraps a checked {@code com.stripe.exception.StripeException} from a real API call - never logs/includes any secret or key value (see {@link com.cead.platform.application.billing.StripeGateway}). */
public class StripeApiException extends RuntimeException {

    public StripeApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
