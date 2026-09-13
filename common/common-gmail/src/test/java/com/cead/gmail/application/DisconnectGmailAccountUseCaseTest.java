package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.gmail.domain.GmailAccountNotFoundException;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import org.junit.jupiter.api.Test;

class DisconnectGmailAccountUseCaseTest {

    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final DisconnectGmailAccountUseCase useCase = new DisconnectGmailAccountUseCase(integrations, secrets);

    private void connect(UserId userId, String email) {
        String integrationId = GmailIntegrationId.forEmail(email);
        String secretRef = "ref/" + email;
        secrets.store(secretRef, "token-blob");
        integrations.save(new IntegrationMetadata(userId, integrationId, "GMAIL", email, secretRef, IntegrationStatus.ACTIVE));
    }

    @Test
    void disconnectingOneAccountDoesNotAffectAnother() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com");
        connect(userId, "b@example.com");

        useCase.execute(userId, "a@example.com");

        assertThat(integrations.find(userId, GmailIntegrationId.forEmail("a@example.com"))).isEmpty();
        assertThat(integrations.find(userId, GmailIntegrationId.forEmail("b@example.com"))).isPresent();
    }

    @Test
    void disconnectingAlsoRemovesTheStoredSecret() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com");

        useCase.execute(userId, "a@example.com");

        assertThatThrownBy(() -> secrets.retrieve("ref/a@example.com"))
                .isInstanceOf(com.cead.platform.domain.secret.SecretNotFoundException.class);
    }

    @Test
    void disconnectingAnUnknownAccountIsRejected() {
        UserId userId = UserId.generate();

        assertThatThrownBy(() -> useCase.execute(userId, "nope@example.com")).isInstanceOf(GmailAccountNotFoundException.class);
    }

    @Test
    void anotherUsersAccountCannotBeDisconnected() {
        UserId owner = UserId.generate();
        UserId intruder = UserId.generate();
        connect(owner, "a@example.com");

        assertThatThrownBy(() -> useCase.execute(intruder, "a@example.com")).isInstanceOf(GmailAccountNotFoundException.class);
        assertThat(integrations.find(owner, GmailIntegrationId.forEmail("a@example.com"))).isPresent();
    }
}
