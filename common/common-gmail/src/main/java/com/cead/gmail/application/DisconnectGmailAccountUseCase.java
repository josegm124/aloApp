package com.cead.gmail.application;

import com.cead.gmail.domain.GmailAccountNotFoundException;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.secret.SecretStore;
import com.cead.platform.domain.user.UserId;
import org.springframework.stereotype.Component;

/**
 * Disconnects exactly one of the caller's own Gmail accounts. Targets a single
 * {@code (userId, integrationId)} row - disconnecting one account can never affect any other
 * connected account, Gmail or otherwise, for this or any other user.
 */
@Component
public class DisconnectGmailAccountUseCase {

    private final IntegrationMetadataRepository integrations;
    private final SecretStore secrets;

    public DisconnectGmailAccountUseCase(IntegrationMetadataRepository integrations, SecretStore secrets) {
        this.integrations = integrations;
        this.secrets = secrets;
    }

    public void execute(UserId userId, String accountEmail) {
        String integrationId = GmailIntegrationId.forEmail(accountEmail);
        IntegrationMetadata metadata =
                integrations
                        .find(userId, integrationId)
                        .orElseThrow(
                                () ->
                                        new GmailAccountNotFoundException(
                                                "No connected Gmail account matches " + accountEmail + " for this user."));

        integrations.delete(userId, integrationId);
        secrets.delete(metadata.secretRef());
    }
}
