package com.cead.prospect.saas;

import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.secret.SecretStore;
import com.cead.platform.domain.user.UserId;
import com.cead.prospect.application.port.MailchimpSecretName;
import com.cead.prospect.application.port.SecretKey;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.exception.SecretNotFoundException;
import java.util.Optional;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Production {@link SecretProvider} for SaaS mode (F003): resolves the authenticated caller's own
 * Mailchimp API key via F002's {@link IntegrationMetadataRepository} + {@link SecretStore},
 * instead of the one global Keychain-registered key {@code MacOsKeychainSecretProvider} serves.
 * Existing Mailchimp code ({@code MailchimpCredentialsResolver}, {@code MailchimpHttpClient}) is
 * completely unchanged - both already re-resolve credentials on every call rather than caching
 * them, so swapping which {@code SecretProvider} bean is active is all that's needed.
 *
 * <p>{@code @Primary} rather than adding {@code @Profile("!saas")} to
 * {@code MacOsKeychainSecretProvider}: this keeps F001/F002 and every existing local/Keychain code
 * path completely untouched. When the {@code saas} profile is active, Spring sees two
 * {@code SecretProvider} candidates and deterministically picks this one.
 *
 * <p>{@code MAILCHIMP_SERVER_PREFIX} is deliberately always reported as "not configured": a SaaS
 * user only ever submits their raw Mailchimp API key when connecting the integration, never a
 * separate prefix, so {@code MailchimpCredentialsResolver}'s existing derive-from-key-suffix
 * fallback is exactly the right behaviour here too - no new logic needed for it.
 */
@Component
@Profile("saas")
@Primary
public class SaasMailchimpSecretProvider implements SecretProvider {

    private static final String PRODUCT = "MAILCHIMP";

    private final IntegrationMetadataRepository integrationMetadataRepository;
    private final SecretStore secretStore;

    public SaasMailchimpSecretProvider(
            IntegrationMetadataRepository integrationMetadataRepository, SecretStore secretStore) {
        this.integrationMetadataRepository = integrationMetadataRepository;
        this.secretStore = secretStore;
    }

    @Override
    public String require(SecretKey name) {
        if (name == MailchimpSecretName.MAILCHIMP_SERVER_PREFIX) {
            throw new SecretNotFoundException(
                    "No separate server-prefix secret in SaaS mode; the prefix is derived from the API key.",
                    "MAILCHIMP_SERVER_PREFIX requested in saas mode");
        }
        IntegrationMetadata metadata = requireIntegration();
        return secretStore.retrieve(metadata.secretRef());
    }

    @Override
    public boolean isConfigured(SecretKey name) {
        if (name == MailchimpSecretName.MAILCHIMP_SERVER_PREFIX) {
            return false;
        }
        return findIntegration().isPresent();
    }

    private IntegrationMetadata requireIntegration() {
        return findIntegration()
                .orElseThrow(
                        () ->
                                new SecretNotFoundException(
                                        "Mailchimp is not configured for this user.",
                                        "no ACTIVE integration metadata for userId="
                                                + currentUserId()
                                                + " provider="
                                                + PRODUCT));
    }

    private Optional<IntegrationMetadata> findIntegration() {
        return integrationMetadataRepository
                .find(new UserId(currentUserId()), PRODUCT)
                .filter(metadata -> metadata.status() == IntegrationStatus.ACTIVE);
    }

    private String currentUserId() {
        String userId = CurrentMailchimpUser.get();
        if (userId == null) {
            throw new IllegalStateException(
                    "No authenticated userId set for this call - CurrentMailchimpUser must be set by"
                            + " the Lambda handler before invoking any Mailchimp use case.");
        }
        return userId;
    }
}
