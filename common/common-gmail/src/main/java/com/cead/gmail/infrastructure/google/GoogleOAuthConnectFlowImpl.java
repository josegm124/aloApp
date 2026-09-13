package com.cead.gmail.infrastructure.google;

import com.cead.gmail.application.port.GoogleOAuthConnectFlow;
import com.cead.gmail.config.GmailAwsProperties;
import com.cead.gmail.domain.GmailProviderUnavailableException;
import com.cead.gmail.domain.GmailReauthorizationRequiredException;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.platform.domain.secret.SecretStore;
import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeRequestUrl;
import com.google.api.client.googleapis.auth.oauth2.GoogleRefreshTokenRequest;
import com.google.api.client.googleapis.auth.oauth2.GoogleTokenResponse;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.gson.Gson;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Real {@link GoogleOAuthConnectFlow} using Google's official OAuth2 Java client. Talks only to
 * Google's token endpoints - never the Gmail Data API itself (see
 * {@link com.cead.gmail.infrastructure.google.GoogleGmailClient}). Read-only Gmail V1 needs
 * exactly one scope; nothing here ever requests more.
 */
@Component
public class GoogleOAuthConnectFlowImpl implements GoogleOAuthConnectFlow {

    static final List<String> SCOPES = List.of("https://www.googleapis.com/auth/gmail.readonly");
    private static final Gson GSON = new Gson();
    private static final JsonFactory JSON_FACTORY = GsonFactory.getDefaultInstance();

    private final HttpTransport httpTransport;
    private final SecretStore secrets;
    private final GmailAwsProperties properties;
    private final Clock clock;

    public GoogleOAuthConnectFlowImpl(SecretStore secrets, GmailAwsProperties properties, Clock clock) {
        this.secrets = secrets;
        this.properties = properties;
        this.clock = clock;
        this.httpTransport = newTrustedTransport();
    }

    @Override
    public String buildAuthorizationUrl(String state) {
        requireRedirectUri();
        GoogleOAuthClientCredentials credentials = loadClientCredentials();
        GoogleAuthorizationCodeFlow flow = buildFlow(credentials);
        GoogleAuthorizationCodeRequestUrl url = flow.newAuthorizationUrl();
        return url.setRedirectUri(properties.redirectUri())
                .setState(state)
                .setAccessType("offline")
                // Forces Google's consent screen every time, so a refresh token is issued even on
                // a repeat authorization of the same Google account.
                .setApprovalPrompt("force")
                .build()
                .toString();
    }

    @Override
    public GoogleOAuthTokens exchangeAuthorizationCode(String authorizationCode) {
        requireRedirectUri();
        GoogleOAuthClientCredentials credentials = loadClientCredentials();
        GoogleAuthorizationCodeFlow flow = buildFlow(credentials);
        try {
            GoogleTokenResponse response =
                    flow.newTokenRequest(authorizationCode).setRedirectUri(properties.redirectUri()).execute();
            if (response.getRefreshToken() == null) {
                throw new GmailReauthorizationRequiredException(
                        "Google did not return a refresh token for this authorization. Revoke aloApp's access"
                                + " in the connected Google account and reconnect Gmail.");
            }
            return toTokens(response);
        } catch (TokenResponseException e) {
            throw new GmailReauthorizationRequiredException(
                    "Google rejected the authorization code; the user must reconnect Gmail.");
        } catch (IOException e) {
            throw new GmailProviderUnavailableException("Could not reach Google to exchange the authorization code.", e);
        }
    }

    @Override
    public GoogleOAuthTokens refresh(String refreshToken) {
        GoogleOAuthClientCredentials credentials = loadClientCredentials();
        try {
            GoogleTokenResponse response =
                    new GoogleRefreshTokenRequest(
                                    httpTransport, JSON_FACTORY, refreshToken, credentials.clientId(), credentials.clientSecret())
                            .execute();
            // Google does not always rotate the refresh token on a plain refresh - keep the
            // existing one whenever a new one isn't returned.
            String nextRefreshToken = response.getRefreshToken() != null ? response.getRefreshToken() : refreshToken;
            return toTokens(response.getAccessToken(), nextRefreshToken, response.getExpiresInSeconds());
        } catch (TokenResponseException e) {
            throw new GmailReauthorizationRequiredException(
                    "Google rejected the refresh token; the user must reconnect Gmail.");
        } catch (IOException e) {
            throw new GmailProviderUnavailableException("Could not reach Google to refresh the Gmail access token.", e);
        }
    }

    private GoogleAuthorizationCodeFlow buildFlow(GoogleOAuthClientCredentials credentials) {
        return new GoogleAuthorizationCodeFlow(
                httpTransport, JSON_FACTORY, credentials.clientId(), credentials.clientSecret(), SCOPES);
    }

    private GoogleOAuthClientCredentials loadClientCredentials() {
        return GSON.fromJson(secrets.retrieve(properties.googleOauthClientSecretRef()), GoogleOAuthClientCredentials.class);
    }

    private void requireRedirectUri() {
        if (properties.redirectUri() == null || properties.redirectUri().isBlank()) {
            throw new IllegalStateException(
                    "app.gmail.aws.redirect-uri is not configured - set it to the deployed"
                            + " /gmail/oauth/callback URL before starting a Gmail connect flow.");
        }
    }

    private GoogleOAuthTokens toTokens(GoogleTokenResponse response) {
        return toTokens(response.getAccessToken(), response.getRefreshToken(), response.getExpiresInSeconds());
    }

    private GoogleOAuthTokens toTokens(String accessToken, String refreshToken, Long expiresInSeconds) {
        long ttlSeconds = expiresInSeconds != null ? expiresInSeconds : 3600L;
        Instant expiresAt = clock.instant().plusSeconds(ttlSeconds);
        return new GoogleOAuthTokens(accessToken, refreshToken, expiresAt);
    }

    private static HttpTransport newTrustedTransport() {
        try {
            return com.google.api.client.googleapis.javanet.GoogleNetHttpTransport.newTrustedTransport();
        } catch (GeneralSecurityException | IOException e) {
            return new NetHttpTransport();
        }
    }
}
