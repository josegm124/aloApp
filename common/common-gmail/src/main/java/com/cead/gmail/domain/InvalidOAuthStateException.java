package com.cead.gmail.domain;

/** The callback's {@code state} was missing, already consumed, or expired - the OAuth callback cannot be replayed. */
public class InvalidOAuthStateException extends RuntimeException {

    public InvalidOAuthStateException(String message) {
        super(message);
    }
}
