package com.cead.platform.application.setup;

import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.secret.SecretStore;
import com.cead.platform.domain.setup.InvalidSetupSessionException;
import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.setup.SetupSessionRepository;
import java.util.Locale;
import org.springframework.stereotype.Service;

/**
 * Stage 4 B1/B6: redeems a setup token exactly once, storing the submitted credential and marking
 * the integration usable - deliberately does <b>not</b> call out to the provider to validate the
 * credential (Stage 4 B6: credential capture/storage is a separate concern from provider
 * connectivity validation, which stays {@code DEFERRED_TO_PRODUCTION_ACCEPTANCE}).
 * {@code IntegrationStatus.ACTIVE} here means "a credential is stored and will be used on the next
 * call" - the same meaning F004's {@code CompleteGmailOAuthUseCase} already gives it, not a new
 * claim that the credential actually works against the real provider.
 */
@Service
public class CompleteIntegrationSetupUseCase {

    private final SetupSessionRepository setupSessions;
    private final IntegrationMetadataRepository integrations;
    private final SecretStore secretStore;

    public CompleteIntegrationSetupUseCase(
            SetupSessionRepository setupSessions,
            IntegrationMetadataRepository integrations,
            SecretStore secretStore) {
        this.setupSessions = setupSessions;
        this.integrations = integrations;
        this.secretStore = secretStore;
    }

    /**
     * @param credentialValue must already be validated non-blank by the caller - this method
     *     always consumes the token on any lookup, so callers should reject an obviously-empty
     *     submission before invoking this (an empty-field mistake shouldn't burn a one-time link).
     */
    public IntegrationSetupCompleted execute(String provider, String rawToken, String credentialValue) {
        String normalized = provider == null ? "" : provider.trim().toUpperCase(Locale.ROOT);
        String tokenHash = SetupToken.hash(rawToken);

        SetupSession session =
                setupSessions
                        .consume(tokenHash)
                        .orElseThrow(
                                () -> new InvalidSetupSessionException(
                                        "Setup token not found, expired, or already used."));

        if (!session.provider().equals(normalized)) {
            // Already consumed above regardless of this check: a provider mismatch is a
            // malformed/adversarial request, not a normal user mistake, so it burns the link too.
            throw new InvalidSetupSessionException(
                    "Setup token was minted for provider " + session.provider() + ", not " + normalized + ".");
        }

        String secretRef = "aloapp/users/" + session.userId().value() + "/" + normalized.toLowerCase(Locale.ROOT);
        secretStore.store(secretRef, credentialValue);
        integrations.save(
                new IntegrationMetadata(
                        session.userId(), normalized, normalized, null, secretRef, IntegrationStatus.ACTIVE));

        return new IntegrationSetupCompleted(session.userId(), normalized);
    }
}
