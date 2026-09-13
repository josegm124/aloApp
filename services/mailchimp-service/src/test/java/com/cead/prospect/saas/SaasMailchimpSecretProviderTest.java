package com.cead.prospect.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import com.cead.prospect.application.port.MailchimpSecretName;
import com.cead.prospect.exception.SecretNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SaasMailchimpSecretProviderTest {

    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final SaasMailchimpSecretProvider provider = new SaasMailchimpSecretProvider(integrations, secrets);

    @AfterEach
    void clearThreadLocal() {
        CurrentMailchimpUser.clear();
    }

    @Test
    void resolvesTheCurrentUsersApiKeyThroughTheirIntegration() {
        UserId userId = UserId.generate();
        String secretRef = "aloapp/users/" + userId.value() + "/mailchimp";
        integrations.save(new IntegrationMetadata(userId, "MAILCHIMP", "MAILCHIMP", null, secretRef, IntegrationStatus.ACTIVE));
        secrets.store(secretRef, "the-real-api-key-us21");
        CurrentMailchimpUser.set(userId.value());

        assertThat(provider.require(MailchimpSecretName.MAILCHIMP_API_KEY)).isEqualTo("the-real-api-key-us21");
        assertThat(provider.isConfigured(MailchimpSecretName.MAILCHIMP_API_KEY)).isTrue();
    }

    @Test
    void missingIntegrationThrowsSecretNotFound() {
        CurrentMailchimpUser.set(UserId.generate().value());

        assertThatThrownBy(() -> provider.require(MailchimpSecretName.MAILCHIMP_API_KEY))
                .isInstanceOf(SecretNotFoundException.class);
        assertThat(provider.isConfigured(MailchimpSecretName.MAILCHIMP_API_KEY)).isFalse();
    }

    @Test
    void disabledIntegrationIsTreatedAsNotConfigured() {
        UserId userId = UserId.generate();
        integrations.save(new IntegrationMetadata(userId, "MAILCHIMP", "MAILCHIMP", null, "ref", IntegrationStatus.DISABLED));
        CurrentMailchimpUser.set(userId.value());

        assertThat(provider.isConfigured(MailchimpSecretName.MAILCHIMP_API_KEY)).isFalse();
        assertThatThrownBy(() -> provider.require(MailchimpSecretName.MAILCHIMP_API_KEY))
                .isInstanceOf(SecretNotFoundException.class);
    }

    @Test
    void anotherUsersSecretRefCannotBeResolved() {
        UserId owner = UserId.generate();
        UserId intruder = UserId.generate();
        String secretRef = "aloapp/users/" + owner.value() + "/mailchimp";
        integrations.save(new IntegrationMetadata(owner, "MAILCHIMP", "MAILCHIMP", null, secretRef, IntegrationStatus.ACTIVE));
        secrets.store(secretRef, "owners-api-key");

        CurrentMailchimpUser.set(intruder.value());

        assertThatThrownBy(() -> provider.require(MailchimpSecretName.MAILCHIMP_API_KEY))
                .isInstanceOf(SecretNotFoundException.class);
    }

    @Test
    void serverPrefixIsAlwaysReportedUnconfigured_derivedFromApiKeyInstead() {
        UserId userId = UserId.generate();
        integrations.save(new IntegrationMetadata(userId, "MAILCHIMP", "MAILCHIMP", null, "ref", IntegrationStatus.ACTIVE));
        CurrentMailchimpUser.set(userId.value());

        assertThat(provider.isConfigured(MailchimpSecretName.MAILCHIMP_SERVER_PREFIX)).isFalse();
    }
}
