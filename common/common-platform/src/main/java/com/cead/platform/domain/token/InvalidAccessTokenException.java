package com.cead.platform.domain.token;

/** Thrown by {@link AccessTokenService#validate} for any token that must not be trusted. */
public class InvalidAccessTokenException extends RuntimeException {

    public enum Reason {
        EXPIRED,
        MALFORMED,
        BAD_SIGNATURE
    }

    private final Reason reason;

    public InvalidAccessTokenException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
