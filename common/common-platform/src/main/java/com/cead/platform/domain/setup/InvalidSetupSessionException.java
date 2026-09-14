package com.cead.platform.domain.setup;

/**
 * Thrown whenever a setup token cannot be redeemed - not found, expired, already consumed, or
 * bound to a different provider than the one in the request. Deliberately one exception for all
 * four causes: the browser-facing response is the same generic "this link is no longer valid" in
 * every case (Stage 4 B2/B8) - {@link #getMessage()} carries the specific reason for logs/audit
 * only, never for display.
 */
public class InvalidSetupSessionException extends RuntimeException {

    public InvalidSetupSessionException(String reason) {
        super(reason);
    }
}
