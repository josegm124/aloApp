package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.gmail.domain.EmailMessage;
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
import java.util.List;
import org.junit.jupiter.api.Test;

class GetEmailUseCaseTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final StubGmailClient gmailClient = new StubGmailClient();
    private final GmailAccountResolver accountResolver = new GmailAccountResolver(integrations);
    private final GmailAccessTokenResolver tokenResolver =
            new GmailAccessTokenResolver(integrations, secrets, new FakeGoogleOAuthConnectFlow(clock), clock);
    private final GetEmailUseCase useCase = new GetEmailUseCase(accountResolver, tokenResolver, gmailClient);

    private void connect(UserId userId, String email, String accessToken) {
        String integrationId = GmailIntegrationId.forEmail(email);
        String secretRef = "ref/" + email;
        secrets.store(secretRef, GoogleOAuthTokensCodec.serialize(new GoogleOAuthTokens(accessToken, "r", clock.instant().plus(Duration.ofHours(1)))));
        integrations.save(new IntegrationMetadata(userId, integrationId, "GMAIL", email, secretRef, IntegrationStatus.ACTIVE));
    }

    @Test
    void fetchesTheRequestedMessageFromTheSelectedAccount() {
        UserId userId = UserId.generate();
        connect(userId, "a@example.com", "token-a");
        EmailMessage message =
                new EmailMessage("m1", "t1", "a@example.com", "sender", List.of(), "subj", Instant.EPOCH, false, "snip", "body", List.of(), List.of());
        gmailClient.messagesById.put("m1", message);

        assertThat(useCase.execute(new GetEmailCommand(userId, "a@example.com", "m1"))).isEqualTo(message);
    }

    @Test
    void anotherUsersAccountIsNeverReachable() {
        UserId owner = UserId.generate();
        UserId intruder = UserId.generate();
        connect(owner, "a@example.com", "token-a");

        assertThatThrownBy(() -> useCase.execute(new GetEmailCommand(intruder, "a@example.com", "m1")))
                .isInstanceOf(com.cead.gmail.domain.GmailAccountNotConnectedException.class);
    }
}
