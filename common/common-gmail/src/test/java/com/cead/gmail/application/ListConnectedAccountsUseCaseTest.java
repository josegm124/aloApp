package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import org.junit.jupiter.api.Test;

class ListConnectedAccountsUseCaseTest {

    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final ListConnectedAccountsUseCase useCase = new ListConnectedAccountsUseCase(integrations);

    @Test
    void listsBothActiveAndDisabledConnectedAccounts() {
        UserId userId = UserId.generate();
        integrations.save(new IntegrationMetadata(userId, GmailIntegrationId.forEmail("a@example.com"), "GMAIL", "a@example.com", "ref-a", IntegrationStatus.ACTIVE));
        integrations.save(new IntegrationMetadata(userId, GmailIntegrationId.forEmail("b@example.com"), "GMAIL", "b@example.com", "ref-b", IntegrationStatus.DISABLED));

        assertThat(useCase.execute(userId)).hasSize(2);
    }

    @Test
    void anotherUsersAccountsAreNeverIncluded() {
        UserId userA = UserId.generate();
        UserId userB = UserId.generate();
        integrations.save(new IntegrationMetadata(userB, GmailIntegrationId.forEmail("b@example.com"), "GMAIL", "b@example.com", "ref-b", IntegrationStatus.ACTIVE));

        assertThat(useCase.execute(userA)).isEmpty();
    }
}
