package com.cead.platform.domain.token;

/** Thrown whenever a presented refresh token cannot be accepted. */
public class InvalidRefreshTokenException extends RuntimeException {

    public enum Reason {
        NOT_FOUND,
        EXPIRED,
        /**
         * The presented token is no longer valid - either it was already rotated away and is now
         * being reused, or its session was already revoked (e.g. by logout). Both cases get the
         * same response: reject, and make sure the whole family stays revoked.
         */
        REUSE_DETECTED
    }

    private final Reason reason;

    public InvalidRefreshTokenException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
