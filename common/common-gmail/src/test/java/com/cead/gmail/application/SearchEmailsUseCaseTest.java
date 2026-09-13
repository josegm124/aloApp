package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.gmail.support.FakeGoogleOAuthConnectFlow;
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
import org.junit.jupiter.api.Test;

class SearchEmailsUseCaseTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final StubGmailClient gmailClient = new StubGmailClient();
    private final GmailAccountResolver accountResolver = new GmailAccountResolver(integrations);
    private final GmailAccessTokenResolver tokenResolver =
            new GmailAccessTokenResolver(integrations, secrets, new FakeGoogleOAuthConnectFlow(clock), clock);
    private final SearchEmailsUseCase useCase =
            new SearchEmailsUseCase(accountResolver, tokenResolver, gmailClient, new GmailQueryBuilder(clock));

    @Test
    void buildsAStructuredQueryFromTheGivenFilters() {
        UserId userId = UserId.generate();
        String integrationId = GmailIntegrationId.forEmail("a@example.com");
        secrets.store("ref", GoogleOAuthTokensCodec.serialize(new GoogleOAuthTokens("token-a", "r", clock.instant().plus(Duration.ofHours(1)))));
        integrations.save(new IntegrationMetadata(userId, integrationId, "GMAIL", "a@example.com", "ref", IntegrationStatus.ACTIVE));

        useCase.execute(new SearchEmailsCommand(userId, null, null, null, true, "boss@example.com", null, "invoice", null, 10));

        assertThat(gmailClient.queriesReceived).containsExactly("is:unread from:\"boss@example.com\" subject:\"invoice\"");
    }
}
