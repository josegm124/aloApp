package com.cead.gmail.domain;

/**
 * Maps to {@code GMAIL_REAUTHORIZATION_REQUIRED}: Google rejected a refresh-token exchange (the
 * user revoked access, or the refresh token expired/was invalidated). Never carries the raw Google
 * error - only that reauthorization is required.
 */
public class GmailReauthorizationRequiredException extends RuntimeException {

    public GmailReauthorizationRequiredException(String message) {
        super(message);
    }
}
