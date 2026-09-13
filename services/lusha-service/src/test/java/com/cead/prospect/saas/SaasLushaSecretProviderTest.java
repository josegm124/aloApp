package com.cead.prospect.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import com.cead.prospect.application.port.LushaSecretName;
import com.cead.prospect.exception.SecretNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SaasLushaSecretProviderTest {

    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final SaasLushaSecretProvider provider = new SaasLushaSecretProvider(integrations, secrets);

    @AfterEach
    void clearThreadLocal() {
        CurrentLushaUser.clear();
    }

    @Test
    void resolvesTheCurrentUsersApiKeyThroughTheirIntegration() {
        UserId userId = UserId.generate();
        String secretRef = "aloapp/users/" + userId.value() + "/lusha";
        integrations.save(new IntegrationMetadata(userId, "LUSHA", "LUSHA", null, secretRef, IntegrationStatus.ACTIVE));
        secrets.store(secretRef, "the-real-lusha-api-key");
        CurrentLushaUser.set(userId.value());

        assertThat(provider.require(LushaSecretName.LUSHA_API_KEY)).isEqualTo("the-real-lusha-api-key");
        assertThat(provider.isConfigured(LushaSecretName.LUSHA_API_KEY)).isTrue();
    }

    @Test
    void missingIntegrationThrowsSecretNotFound() {
        CurrentLushaUser.set(UserId.generate().value());

        assertThatThrownBy(() -> provider.require(LushaSecretName.LUSHA_API_KEY)).isInstanceOf(SecretNotFoundException.class);
        assertThat(provider.isConfigured(LushaSecretName.LUSHA_API_KEY)).isFalse();
    }

    @Test
    void disabledIntegrationIsTreatedAsNotConfigured() {
        UserId userId = UserId.generate();
        integrations.save(new IntegrationMetadata(userId, "LUSHA", "LUSHA", null, "ref", IntegrationStatus.DISABLED));
        CurrentLushaUser.set(userId.value());

        assertThat(provider.isConfigured(LushaSecretName.LUSHA_API_KEY)).isFalse();
        assertThatThrownBy(() -> provider.require(LushaSecretName.LUSHA_API_KEY)).isInstanceOf(SecretNotFoundException.class);
    }

    /** TENANT ISOLATION: user A must never be able to resolve user B's Lusha integration/secret. */
    @Test
    void anotherUsersSecretRefCannotBeResolved() {
        UserId owner = UserId.generate();
        UserId intruder = UserId.generate();
        String secretRef = "aloapp/users/" + owner.value() + "/lusha";
        integrations.save(new IntegrationMetadata(owner, "LUSHA", "LUSHA", null, secretRef, IntegrationStatus.ACTIVE));
        secrets.store(secretRef, "owners-api-key");

        CurrentLushaUser.set(intruder.value());

        assertThatThrownBy(() -> provider.require(LushaSecretName.LUSHA_API_KEY)).isInstanceOf(SecretNotFoundException.class);
    }
}
