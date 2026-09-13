package com.cead.gmail.application;

import com.cead.gmail.application.port.GoogleOAuthConnectFlow;
import com.cead.gmail.domain.ConnectedGmailAccount;
import com.cead.gmail.domain.GmailAccountNotConnectedException;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.secret.SecretStore;
import java.time.Clock;
import org.springframework.stereotype.Component;

/**
 * The transparent-refresh orchestration F004 §5 requires: load the integration, load its Google
 * OAuth secret, use the access token if still valid, otherwise refresh through Google and persist
 * the refreshed material back to the same {@code secretRef} before returning. The LLM/MCP caller
 * never has to know any of this happened.
 */
@Component
public class GmailAccessTokenResolver {

    private final IntegrationMetadataRepository integrations;
    private final SecretStore secrets;
    private final GoogleOAuthConnectFlow oauthFlow;
    private final Clock clock;

    public GmailAccessTokenResolver(
            IntegrationMetadataRepository integrations,
            SecretStore secrets,
            GoogleOAuthConnectFlow oauthFlow,
            Clock clock) {
        this.integrations = integrations;
        this.secrets = secrets;
        this.oauthFlow = oauthFlow;
        this.clock = clock;
    }

    public String resolveAccessToken(ConnectedGmailAccount account) {
        IntegrationMetadata metadata =
                integrations
                        .find(account.userId(), account.integrationId())
                        .filter(m -> m.status() == IntegrationStatus.ACTIVE)
                        .orElseThrow(
                                () ->
                                        new GmailAccountNotConnectedException(
                                                "Gmail account " + account.email() + " is not connected for this user."));

        GoogleOAuthTokens tokens = GoogleOAuthTokensCodec.deserialize(secrets.retrieve(metadata.secretRef()));
        if (!tokens.isAccessTokenExpired(clock.instant())) {
            return tokens.accessToken();
        }

        GoogleOAuthTokens refreshed = oauthFlow.refresh(tokens.refreshToken());
        secrets.store(metadata.secretRef(), GoogleOAuthTokensCodec.serialize(refreshed));
        return refreshed.accessToken();
    }
}
