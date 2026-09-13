package com.cead.gmail.application;

import com.cead.gmail.application.port.GmailClient;
import com.cead.gmail.application.port.GoogleOAuthConnectFlow;
import com.cead.gmail.application.port.OAuthStateRepository;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.gmail.domain.InvalidOAuthStateException;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.secret.SecretStore;
import com.cead.platform.domain.user.UserId;
import org.springframework.stereotype.Component;

/**
 * Handles the Google OAuth redirect callback: resolves {@code state} back to the original aloApp
 * user (never trusting anything the callback itself claims), exchanges the authorization code for
 * tokens, discovers the connected Gmail address, and persists exactly what F004 §3 requires -
 * token material to Secrets Manager, metadata (never a token) to DynamoDB.
 */
@Component
public class CompleteGmailOAuthUseCase {

    private final OAuthStateRepository stateRepository;
    private final GoogleOAuthConnectFlow oauthFlow;
    private final GmailClient gmailClient;
    private final IntegrationMetadataRepository integrations;
    private final SecretStore secrets;

    public CompleteGmailOAuthUseCase(
            OAuthStateRepository stateRepository,
            GoogleOAuthConnectFlow oauthFlow,
            GmailClient gmailClient,
            IntegrationMetadataRepository integrations,
            SecretStore secrets) {
        this.stateRepository = stateRepository;
        this.oauthFlow = oauthFlow;
        this.gmailClient = gmailClient;
        this.integrations = integrations;
        this.secrets = secrets;
    }

    public CompleteGmailOAuthResult execute(String authorizationCode, String state) {
        UserId userId =
                stateRepository
                        .consume(state)
                        .orElseThrow(
                                () ->
                                        new InvalidOAuthStateException(
                                                "This Gmail connect link has already been used or has expired. Start"
                                                        + " over from aloApp."));

        GoogleOAuthTokens tokens = oauthFlow.exchangeAuthorizationCode(authorizationCode);
        String normalizedEmail = GmailIntegrationId.normalizeEmail(gmailClient.fetchProfileEmail(tokens.accessToken()));
        String integrationId = GmailIntegrationId.forEmail(normalizedEmail);
        String secretRef = "aloapp/users/" + userId.value() + "/gmail/" + normalizedEmail;

        secrets.store(secretRef, GoogleOAuthTokensCodec.serialize(tokens));
        integrations.save(
                new IntegrationMetadata(
                        userId, integrationId, GmailIntegrationId.PROVIDER, normalizedEmail, secretRef, IntegrationStatus.ACTIVE));

        return new CompleteGmailOAuthResult(userId, normalizedEmail);
    }
}
