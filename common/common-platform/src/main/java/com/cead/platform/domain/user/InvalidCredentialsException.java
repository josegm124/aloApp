package com.cead.platform.domain.user;

/**
 * Thrown by login when the email/password pair does not match. Deliberately carries no detail
 * about which half was wrong - that distinction must never reach the caller.
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException(String message) {
        super(message);
    }
}
