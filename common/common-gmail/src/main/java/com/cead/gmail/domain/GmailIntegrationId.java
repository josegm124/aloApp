package com.cead.gmail.domain;

import java.util.Locale;

/**
 * Builds the {@code integrationId}/{@code accountIdentifier} pair for one connected Gmail account.
 * Emails are normalized (trimmed, lower-cased) before use so the same account can never collide or
 * duplicate under this provider purely because of casing - two connect attempts for
 * {@code "A@Example.com"} and {@code "a@example.com"} always resolve to the same record.
 */
public final class GmailIntegrationId {

    public static final String PROVIDER = "GMAIL";

    private GmailIntegrationId() {}

    public static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Gmail account email must not be blank.");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public static String forEmail(String email) {
        return PROVIDER + "#" + normalizeEmail(email);
    }
}
