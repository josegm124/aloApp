package com.cead.gmail.application.port;

import com.cead.gmail.domain.GoogleOAuthTokens;

/**
 * Outbound port to Google's OAuth2 protocol endpoints only (authorization URL, code exchange,
 * token refresh) - never the Gmail Data API itself (see {@link GmailClient}). Implementations must
 * never log a token value, and must throw {@code GmailReauthorizationRequiredException} (not a raw
 * Google error) when Google rejects a refresh.
 */
public interface GoogleOAuthConnectFlow {

    /** The URL to send the user's browser to; {@code state} round-trips back on the callback unmodified. */
    String buildAuthorizationUrl(String state);

    GoogleOAuthTokens exchangeAuthorizationCode(String authorizationCode);

    /** Throws {@code GmailReauthorizationRequiredException} if Google rejects the refresh token. */
    GoogleOAuthTokens refresh(String refreshToken);
}
