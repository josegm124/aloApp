package com.cead.prospect.saas;

import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.secret.SecretStore;
import com.cead.platform.domain.user.UserId;
import com.cead.prospect.application.port.SecretKey;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.exception.SecretNotFoundException;
import java.util.Optional;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Production {@link SecretProvider} for SaaS mode (F005): resolves the authenticated caller's own
 * Lusha API key via F002's {@link IntegrationMetadataRepository} + {@link SecretStore}, instead of
 * the one global Keychain-registered key {@code MacOsKeychainSecretProvider} serves. Mirrors F003's
 * {@code SaasMailchimpSecretProvider} exactly - Lusha, like Mailchimp, is a single-account provider
 * (integrationId == provider == {@code "LUSHA"}), so unlike Gmail there is no per-account fan-out to
 * resolve here. {@code LushaSecretName} has exactly one constant, so unlike Mailchimp's provider
 * there is no special-cased secret name to reject.
 *
 * <p>{@code @Primary} rather than adding {@code @Profile("!saas")} to
 * {@code MacOsKeychainSecretProvider}: keeps every existing local/Keychain code path completely
 * untouched. When the {@code saas} profile is active, Spring sees two {@code SecretProvider}
 * candidates and deterministically picks this one.
 */
@Component
@Profile("saas")
@Primary
public class SaasLushaSecretProvider implements SecretProvider {

    private static final String PRODUCT = "LUSHA";

    private final IntegrationMetadataRepository integrationMetadataRepository;
    private final SecretStore secretStore;

    public SaasLushaSecretProvider(IntegrationMetadataRepository integrationMetadataRepository, SecretStore secretStore) {
        this.integrationMetadataRepository = integrationMetadataRepository;
        this.secretStore = secretStore;
    }

    @Override
    public String require(SecretKey name) {
        IntegrationMetadata metadata = requireIntegration();
        return secretStore.retrieve(metadata.secretRef());
    }

    @Override
    public boolean isConfigured(SecretKey name) {
        return findIntegration().isPresent();
    }

    private IntegrationMetadata requireIntegration() {
        return findIntegration()
                .orElseThrow(
                        () ->
                                new SecretNotFoundException(
                                        "Lusha is not configured for this user.",
                                        "no ACTIVE integration metadata for userId=" + currentUserId() + " provider=" + PRODUCT));
    }

    private Optional<IntegrationMetadata> findIntegration() {
        return integrationMetadataRepository
                .find(new UserId(currentUserId()), PRODUCT)
                .filter(metadata -> metadata.status() == IntegrationStatus.ACTIVE);
    }

    private String currentUserId() {
        String userId = CurrentLushaUser.get();
        if (userId == null) {
            throw new IllegalStateException(
                    "No authenticated userId set for this call - CurrentLushaUser must be set by the"
                            + " Lambda handler before invoking any Lusha use case.");
        }
        return userId;
    }
}
