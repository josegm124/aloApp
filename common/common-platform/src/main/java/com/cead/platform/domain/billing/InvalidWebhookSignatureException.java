package com.cead.platform.domain.billing;

/** Thrown when a webhook payload's Stripe signature doesn't verify - the request is never processed as if genuine (security.md: verify before processing, always). */
public class InvalidWebhookSignatureException extends RuntimeException {

    public InvalidWebhookSignatureException(Throwable cause) {
        super("Stripe webhook signature verification failed.", cause);
    }
}
