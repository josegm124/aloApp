package com.cead.gmail.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Gmail-specific AWS configuration, kept separate from common-platform's frozen
 * {@code PlatformAwsProperties}/{@code PlatformCatalogAwsProperties} per D4 (that module stays
 * provider-agnostic). {@code redirectUri} has no sane default - it is the deployed
 * {@code /gmail/oauth/callback} URL, only known once a stage/domain exists - so it is left blank
 * here and {@link com.cead.gmail.infrastructure.google.GoogleOAuthConnectFlowImpl} fails fast
 * (never invents one) if a connect flow is attempted before it is configured.
 */
@ConfigurationProperties(prefix = "app.gmail.aws")
public record GmailAwsProperties(String oauthStateTableName, String googleOauthClientSecretRef, String redirectUri) {

    public GmailAwsProperties {
        oauthStateTableName =
                oauthStateTableName == null || oauthStateTableName.isBlank()
                        ? "aloapp-gmail-oauth-state"
                        : oauthStateTableName;
        googleOauthClientSecretRef =
                googleOauthClientSecretRef == null || googleOauthClientSecretRef.isBlank()
                        ? "aloapp/platform/google-oauth-client"
                        : googleOauthClientSecretRef;
    }
}
