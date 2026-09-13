package com.cead.gmail.domain;

/** Maps to {@code GMAIL_ACCOUNT_NOT_FOUND}: the caller has other Gmail accounts, but not the one requested. */
public class GmailAccountNotFoundException extends RuntimeException {

    public GmailAccountNotFoundException(String message) {
        super(message);
    }
}
