package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.gmail.domain.InvalidOAuthStateException;
import com.cead.gmail.support.FakeGoogleOAuthConnectFlow;
import com.cead.gmail.support.InMemoryOAuthStateRepository;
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

class CompleteGmailOAuthUseCaseTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryOAuthStateRepository stateRepository = new InMemoryOAuthStateRepository(clock);
    private final FakeGoogleOAuthConnectFlow oauthFlow = new FakeGoogleOAuthConnectFlow(clock);
    private final StubGmailClient gmailClient = new StubGmailClient();
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final CompleteGmailOAuthUseCase useCase =
            new CompleteGmailOAuthUseCase(stateRepository, oauthFlow, gmailClient, integrations, secrets);

    @Test
    void successfulCallbackPersistsMetadataToIntegrationsAndTokensToSecretsOnly() {
        UserId userId = UserId.generate();
        stateRepository.save("state-1", userId, clock.instant().plusSeconds(600));
        oauthFlow.tokensByAuthorizationCode.put("code-1", new GoogleOAuthTokens("access-1", "refresh-1", clock.instant().plus(Duration.ofHours(1))));
        gmailClient.profileEmailByAccessToken.put("access-1", "Connected@Example.com");

        CompleteGmailOAuthResult result = useCase.execute("code-1", "state-1");

        assertThat(result.userId()).isEqualTo(userId);
        assertThat(result.connectedEmail()).isEqualTo("connected@example.com");

        String integrationId = GmailIntegrationId.forEmail("connected@example.com");
        IntegrationMetadata metadata = integrations.find(userId, integrationId).orElseThrow();
        assertThat(metadata.provider()).isEqualTo("GMAIL");
        assertThat(metadata.accountIdentifier()).isEqualTo("connected@example.com");
        assertThat(metadata.status()).isEqualTo(IntegrationStatus.ACTIVE);
        // The metadata record itself never carries token material - only a reference to it.
        assertThat(metadata.secretRef()).doesNotContain("access-1").doesNotContain("refresh-1");

        assertThat(secrets.retrieve(metadata.secretRef())).contains("access-1").contains("refresh-1");
    }

    @Test
    void theCallbackCannotBeReplayed() {
        UserId userId = UserId.generate();
        stateRepository.save("state-1", userId, clock.instant().plusSeconds(600));
        oauthFlow.tokensByAuthorizationCode.put("code-1", new GoogleOAuthTokens("access-1", "refresh-1", clock.instant().plus(Duration.ofHours(1))));
        gmailClient.profileEmailByAccessToken.put("access-1", "a@example.com");

        useCase.execute("code-1", "state-1");

        assertThatThrownBy(() -> useCase.execute("code-1", "state-1")).isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void anUnknownOrExpiredStateIsRejected() {
        assertThatThrownBy(() -> useCase.execute("code-1", "never-issued-state"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }
}
