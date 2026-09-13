package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.gmail.domain.GmailAccountNotConnectedException;
import com.cead.gmail.domain.GmailAccountNotFoundException;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import org.junit.jupiter.api.Test;

class GmailAccountResolverTest {

    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final GmailAccountResolver resolver = new GmailAccountResolver(integrations);

    private void connect(UserId userId, String email) {
        integrations.save(
                new IntegrationMetadata(
                        userId, GmailIntegrationId.forEmail(email), "GMAIL", email.toLowerCase(), "secret-ref", IntegrationStatus.ACTIVE));
    }

    @Test
    void userWithNoConnectedAccountsIsRejected() {
        assertThatThrownBy(() -> resolver.resolve(UserId.generate(), null))
                .isInstanceOf(GmailAccountNotConnectedException.class);
    }

    @Test
    void oneUserCanHaveMultipleConnectedAccounts() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com");
        connect(userId, "b@example.com");

        assertThat(resolver.resolve(userId, null)).hasSize(2).extracting("email").containsExactlyInAnyOrder(
                "a@example.com", "b@example.com");
    }

    @Test
    void selectingASpecificAccountReturnsOnlyThatOne() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com");
        connect(userId, "b@example.com");

        assertThat(resolver.resolve(userId, "a@example.com")).hasSize(1).extracting("email").containsExactly("a@example.com");
    }

    @Test
    void selectingAnUnknownAccountIsRejected() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com");

        assertThatThrownBy(() -> resolver.resolve(userId, "nope@example.com"))
                .isInstanceOf(GmailAccountNotFoundException.class);
    }

    @Test
    void userACannotSeeUserBsGmailIntegrations() {
        UserId userA = UserId.generate();
        UserId userB = UserId.generate();
        connect(userB, "b@example.com");

        assertThatThrownBy(() -> resolver.resolve(userA, null)).isInstanceOf(GmailAccountNotConnectedException.class);
        assertThatThrownBy(() -> resolver.resolve(userA, "b@example.com")).isInstanceOf(GmailAccountNotConnectedException.class);
    }

    @Test
    void resolveOneRequiresDisambiguationWhenMultipleAccountsExist() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com");
        connect(userId, "b@example.com");

        assertThatThrownBy(() -> resolver.resolveOne(userId, null)).isInstanceOf(GmailAccountNotFoundException.class);
        assertThat(resolver.resolveOne(userId, "a@example.com").email()).isEqualTo("a@example.com");
    }

    @Test
    void disabledAccountsAreNotResolvedForReadAccess() {
        UserId userId = UserId.generate();
        integrations.save(
                new IntegrationMetadata(
                        userId, GmailIntegrationId.forEmail("a@example.com"), "GMAIL", "a@example.com", "ref", IntegrationStatus.DISABLED));

        assertThatThrownBy(() -> resolver.resolve(userId, null)).isInstanceOf(GmailAccountNotConnectedException.class);
    }
}
