package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.gmail.domain.EmailSummary;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.gmail.support.StubGmailClient;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class ListEmailsUseCaseTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final StubGmailClient gmailClient = new StubGmailClient();
    private final GmailAccountResolver accountResolver = new GmailAccountResolver(integrations);
    private final GmailAccessTokenResolver tokenResolver =
            new GmailAccessTokenResolver(integrations, secrets, new com.cead.gmail.support.FakeGoogleOAuthConnectFlow(clock), clock);
    private final ListEmailsUseCase useCase = new ListEmailsUseCase(accountResolver, tokenResolver, gmailClient);

    private void connect(UserId userId, String email, String accessToken) {
        String integrationId = GmailIntegrationId.forEmail(email);
        String secretRef = "ref/" + email;
        secrets.store(secretRef, GoogleOAuthTokensCodec.serialize(new com.cead.gmail.domain.GoogleOAuthTokens(accessToken, "r", clock.instant().plus(Duration.ofHours(1)))));
        integrations.save(new IntegrationMetadata(userId, integrationId, "GMAIL", email, secretRef, IntegrationStatus.ACTIVE));
    }

    private EmailSummary summary(String id, String account, Instant date) {
        return new EmailSummary(id, "thread-" + id, account, "sender", List.of(), "subject", date, false, "snippet");
    }

    @Test
    void listsEmailsAcrossAllConnectedAccountsMergedAndSortedNewestFirst() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com", "token-a");
        connect(userId, "b@example.com", "token-b");
        gmailClient.emailsByAccessToken.put("token-a", List.of(summary("1", "a@example.com", Instant.parse("2026-09-01T00:00:00Z"))));
        gmailClient.emailsByAccessToken.put("token-b", List.of(summary("2", "b@example.com", Instant.parse("2026-09-05T00:00:00Z"))));

        EmailQueryResult result = useCase.execute(new ListEmailsCommand(userId, null, null, 10));

        assertThat(result.emails()).extracting(EmailSummary::id).containsExactly("2", "1");
        assertThat(result.accountsQueried()).containsExactlyInAnyOrder("a@example.com", "b@example.com");
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void oneFailingAccountDoesNotBlockTheOthersResults() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com", "token-a");
        connect(userId, "b@example.com", "token-b");
        gmailClient.emailsByAccessToken.put("token-a", List.of(summary("1", "a@example.com", Instant.parse("2026-09-01T00:00:00Z"))));
        gmailClient.deniedForAccessToken = "token-b";

        EmailQueryResult result = useCase.execute(new ListEmailsCommand(userId, null, null, 10));

        assertThat(result.emails()).extracting(EmailSummary::id).containsExactly("1");
        assertThat(result.errors()).hasSize(1);
        assertThat(result.errors().get(0).errorCode()).isEqualTo("GMAIL_PERMISSION_DENIED");
    }

    @Test
    void unreadFilterBuildsTheExpectedQuery() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com", "token-a");

        useCase.execute(new ListEmailsCommand(userId, null, true, 10));

        assertThat(gmailClient.queriesReceived).containsExactly("is:unread");
    }
}
