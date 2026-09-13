package com.cead.gmail.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.CompleteGmailOAuthUseCase;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.gmail.support.FakeGoogleOAuthConnectFlow;
import com.cead.gmail.support.InMemoryOAuthStateRepository;
import com.cead.gmail.support.StubGmailClient;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** No Authorizer context is set up here on purpose - this route is deliberately public. */
class GmailOAuthCallbackLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryOAuthStateRepository stateRepository = new InMemoryOAuthStateRepository(clock);
    private final FakeGoogleOAuthConnectFlow oauthFlow = new FakeGoogleOAuthConnectFlow(clock);
    private final StubGmailClient gmailClient = new StubGmailClient();
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final GmailOAuthCallbackLambdaHandler handler =
            new GmailOAuthCallbackLambdaHandler(
                    new CompleteGmailOAuthUseCase(stateRepository, oauthFlow, gmailClient, integrations, secrets), audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String code, String state) {
        return new APIGatewayProxyRequestEvent().withQueryStringParameters(Map.of("code", code, "state", state));
    }

    @Test
    void successfulCallbackReturns200AndAuditsUnderTheResolvedUser() {
        UserId userId = UserId.generate();
        stateRepository.save("state-1", userId, clock.instant().plusSeconds(600));
        oauthFlow.tokensByAuthorizationCode.put("code-1", new GoogleOAuthTokens("access-1", "refresh-1", clock.instant().plus(Duration.ofHours(1))));
        gmailClient.profileEmailByAccessToken.put("access-1", "a@example.com");

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor("code-1", "state-1"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("connectedEmail").contains("a@example.com");
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).userId()).isEqualTo(userId.value());
        assertThat(audit.records().get(0).success()).isTrue();
    }

    @Test
    void invalidStateIsRejectedWithoutAnAuditRecord() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor("code-1", "never-issued"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("GMAIL_OAUTH_STATE_INVALID");
        // No resolved userId means nothing to attribute an audit row to.
        assertThat(audit.records()).isEmpty();
    }

    @Test
    void theCallbackCannotBeReplayed() {
        UserId userId = UserId.generate();
        stateRepository.save("state-1", userId, clock.instant().plusSeconds(600));
        oauthFlow.tokensByAuthorizationCode.put("code-1", new GoogleOAuthTokens("access-1", "refresh-1", clock.instant().plus(Duration.ofHours(1))));
        gmailClient.profileEmailByAccessToken.put("access-1", "a@example.com");
        handler.handleRequest(eventFor("code-1", "state-1"), null);

        APIGatewayProxyResponseEvent replay = handler.handleRequest(eventFor("code-1", "state-1"), null);

        assertThat(replay.getStatusCode()).isEqualTo(400);
    }
}
