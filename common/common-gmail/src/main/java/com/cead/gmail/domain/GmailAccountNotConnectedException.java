package com.cead.gmail.domain;

/** Maps to {@code GMAIL_ACCOUNT_NOT_CONNECTED}: the caller has no ACTIVE Gmail integration at all. */
public class GmailAccountNotConnectedException extends RuntimeException {

    public GmailAccountNotConnectedException(String message) {
        super(message);
    }
}
