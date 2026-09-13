package com.cead.gmail.domain;

/** Maps to {@code GMAIL_PERMISSION_DENIED}: Gmail rejected the request as forbidden for the granted scope/account. */
public class GmailPermissionDeniedException extends RuntimeException {

    public GmailPermissionDeniedException(String message) {
        super(message);
    }
}
