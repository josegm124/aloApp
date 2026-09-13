package com.cead.gmail.domain;

import java.time.Instant;

/**
 * The exact material {@code SecretStore} persists for one connected Gmail account, serialized as
 * JSON - never logged, never returned to an MCP client. {@code refreshToken} is long-lived;
 * {@code accessToken}/{@code accessTokenExpiresAt} are refreshed transparently by
 * {@code GmailAccessTokenResolver} whenever the access token has expired.
 */
public record GoogleOAuthTokens(String accessToken, String refreshToken, Instant accessTokenExpiresAt) {

    public boolean isAccessTokenExpired(Instant now) {
        return !accessTokenExpiresAt.isAfter(now);
    }
}
