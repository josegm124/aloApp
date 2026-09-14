package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.setup.CompleteIntegrationSetupUseCase;
import com.cead.platform.application.setup.SetupToken;
import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import com.cead.platform.support.InMemorySetupSessionRepository;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CompleteIntegrationSetupLambdaHandlerTest {

    private static final String REAL_CREDENTIAL_VALUE = "test-double-api-key-never-a-real-one";

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private final InMemorySetupSessionRepository sessions = new InMemorySetupSessionRepository(clock);
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final CompleteIntegrationSetupUseCase useCase =
            new CompleteIntegrationSetupUseCase(sessions, integrations, secrets);
    private final CompleteIntegrationSetupLambdaHandler handler =
            new CompleteIntegrationSetupLambdaHandler(useCase, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String provider, String token, String apiKeyFormValue) {
        var event = new APIGatewayProxyRequestEvent().withPathParameters(Map.of("provider", provider, "token", token));
        if (apiKeyFormValue != null) {
            event.setBody("apiKey=" + URLEncoder.encode(apiKeyFormValue, StandardCharsets.UTF_8));
        } else {
            event.setBody("");
        }
        return event;
    }

    private String seedSession(UserId userId, String provider) {
        SetupToken.Generated token = SetupToken.generate();
        sessions.save(new SetupSession(token.tokenHash(), userId, provider, clock.instant().plusSeconds(600)));
        return token.rawToken();
    }

    @Test
    void validSubmissionStoresTheCredentialActivatesTheIntegrationAndIsAudited() {
        UserId userId = UserId.generate();
        String rawToken = seedSession(userId, "MAILCHIMP");

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor("mailchimp", rawToken, REAL_CREDENTIAL_VALUE), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getHeaders().get("Content-Type")).contains("text/html");
        assertThat(response.getBody()).doesNotContain(REAL_CREDENTIAL_VALUE); // credential never returned
        assertThat(secrets.retrieve("aloapp/users/" + userId.value() + "/mailchimp")).isEqualTo(REAL_CREDENTIAL_VALUE);
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).userId()).isEqualTo(userId.value());
        assertThat(audit.records().get(0).success()).isTrue();
    }

    @Test
    void blankCredentialIsRejectedWithoutConsumingTheToken() {
        UserId userId = UserId.generate();
        String rawToken = seedSession(userId, "LUSHA");

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor("lusha", rawToken, ""), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(sessions.peek(SetupToken.hash(rawToken))).isPresent(); // token untouched, user can retry
        assertThat(audit.records()).isEmpty();
    }

    @Test
    void missingApiKeyFieldIsRejectedWithoutConsumingTheToken() {
        UserId userId = UserId.generate();
        String rawToken = seedSession(userId, "LUSHA");

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor("lusha", rawToken, null), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(sessions.peek(SetupToken.hash(rawToken))).isPresent();
    }

    @Test
    void unknownOrAlreadyConsumedTokenIsRejected() {
        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor("mailchimp", "never-issued", REAL_CREDENTIAL_VALUE), null);

        assertThat(response.getStatusCode()).isEqualTo(410);
        assertThat(audit.records()).isEmpty();
    }

    @Test
    void wrongProviderInTheUrlIsRejected() {
        UserId userId = UserId.generate();
        String rawToken = seedSession(userId, "MAILCHIMP");

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor("lusha", rawToken, REAL_CREDENTIAL_VALUE), null);

        assertThat(response.getStatusCode()).isEqualTo(410);
        assertThat(integrations.find(userId, "LUSHA")).isEmpty();
        assertThat(integrations.find(userId, "MAILCHIMP")).isEmpty();
    }
}
