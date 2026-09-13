package com.cead.gmail.domain;

/** Maps to {@code GMAIL_PROVIDER_UNAVAILABLE}: a transient Gmail API failure (5xx, timeout, rate limit) unrelated to authorization. */
public class GmailProviderUnavailableException extends RuntimeException {

    public GmailProviderUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
