package com.cead.gmail.application;

import com.cead.gmail.domain.ConnectedGmailAccount;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.user.UserId;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Lists every Gmail account the caller has connected, including a disabled one - unlike
 * {@link GmailAccountResolver} (used by the read use cases), this is a management view, not an
 * access gate, so the caller can see an account that needs reconnecting.
 */
@Component
public class ListConnectedAccountsUseCase {

    private final IntegrationMetadataRepository integrations;

    public ListConnectedAccountsUseCase(IntegrationMetadataRepository integrations) {
        this.integrations = integrations;
    }

    public List<ConnectedGmailAccount> execute(UserId userId) {
        return integrations.listByProvider(userId, GmailIntegrationId.PROVIDER).stream()
                .map(metadata -> new ConnectedGmailAccount(
                        userId, metadata.integrationId(), metadata.accountIdentifier(), metadata.status()))
                .toList();
    }
}
