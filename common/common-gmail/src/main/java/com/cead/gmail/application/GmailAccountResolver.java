package com.cead.gmail.application;

import com.cead.gmail.domain.ConnectedGmailAccount;
import com.cead.gmail.domain.GmailAccountNotConnectedException;
import com.cead.gmail.domain.GmailAccountNotFoundException;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Resolves an (userId, optional accountEmail) selector down to the caller's own ACTIVE connected
 * Gmail account(s) - the one place every read use case enforces "another aloApp user must never
 * access those accounts" and "the account belongs to the caller."
 */
@Component
public class GmailAccountResolver {

    private final IntegrationMetadataRepository integrations;

    public GmailAccountResolver(IntegrationMetadataRepository integrations) {
        this.integrations = integrations;
    }

    public List<ConnectedGmailAccount> listActive(UserId userId) {
        return integrations.listByProvider(userId, GmailIntegrationId.PROVIDER).stream()
                .filter(metadata -> metadata.status() == IntegrationStatus.ACTIVE)
                .map(metadata -> new ConnectedGmailAccount(
                        userId, metadata.integrationId(), metadata.accountIdentifier(), metadata.status()))
                .toList();
    }

    /** {@code accountEmail == null} means "every connected account"; otherwise exactly the one requested. */
    public List<ConnectedGmailAccount> resolve(UserId userId, String accountEmail) {
        List<ConnectedGmailAccount> active = listActive(userId);
        if (active.isEmpty()) {
            throw new GmailAccountNotConnectedException("No Gmail account is connected for this user.");
        }
        if (accountEmail == null || accountEmail.isBlank()) {
            return active;
        }
        String normalized = GmailIntegrationId.normalizeEmail(accountEmail);
        return active.stream()
                .filter(account -> account.email().equals(normalized))
                .findFirst()
                .map(List::of)
                .orElseThrow(() -> new GmailAccountNotFoundException(
                        "No connected Gmail account matches " + accountEmail + " for this user."));
    }

    /** Like {@link #resolve}, but requires exactly one account - either the one named, or the only one the caller has. */
    public ConnectedGmailAccount resolveOne(UserId userId, String accountEmail) {
        List<ConnectedGmailAccount> resolved = resolve(userId, accountEmail);
        if (accountEmail == null && resolved.size() > 1) {
            throw new GmailAccountNotFoundException(
                    "Multiple Gmail accounts are connected; specify which connected account to use.");
        }
        return resolved.get(0);
    }
}
