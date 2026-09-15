package com.cead.platform.domain.billing;

/**
 * Thrown when a client-supplied redirect URL (Checkout's {@code successUrl}/{@code cancelUrl},
 * Portal's {@code returnUrl}) doesn't start with one of the configured allowed origins - closes a
 * real open-redirect gap (these fields used to be accepted with no validation at all).
 */
public class InvalidRedirectUrlException extends RuntimeException {

    public InvalidRedirectUrlException() {
        super("Redirect URL is not on an allowed origin.");
    }
}
