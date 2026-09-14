package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.setup.SetupToken;
import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemorySetupSessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IntegrationSetupPageLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private final InMemorySetupSessionRepository sessions = new InMemorySetupSessionRepository(clock);
    private final IntegrationSetupPageLambdaHandler handler = new IntegrationSetupPageLambdaHandler(sessions);

    private APIGatewayProxyRequestEvent eventFor(String provider, String token) {
        return new APIGatewayProxyRequestEvent().withPathParameters(Map.of("provider", provider, "token", token));
    }

    @Test
    void validTokenRendersTheConnectForm() {
        String token = "raw-token-1";
        sessions.save(new SetupSession(hash(token), UserId.generate(), "MAILCHIMP", clock.instant().plusSeconds(600)));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor("mailchimp", token), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getHeaders().get("Content-Type")).contains("text/html");
        assertThat(response.getBody()).contains("<form").contains("Mailchimp");
    }

    @Test
    void viewingThePageTwiceDoesNotBurnTheToken() {
        String token = "raw-token-2";
        sessions.save(new SetupSession(hash(token), UserId.generate(), "LUSHA", clock.instant().plusSeconds(600)));

        APIGatewayProxyResponseEvent first = handler.handleRequest(eventFor("lusha", token), null);
        APIGatewayProxyResponseEvent second = handler.handleRequest(eventFor("lusha", token), null);

        assertThat(first.getStatusCode()).isEqualTo(200);
        assertThat(second.getStatusCode()).isEqualTo(200);
    }

    @Test
    void unknownTokenShowsAnInvalidLinkPage() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor("mailchimp", "never-issued"), null);

        assertThat(response.getStatusCode()).isEqualTo(410);
        assertThat(response.getBody()).contains("no longer valid");
    }

    @Test
    void expiredTokenShowsAnInvalidLinkPage() {
        String token = "raw-token-3";
        sessions.save(new SetupSession(hash(token), UserId.generate(), "MAILCHIMP", clock.instant().minusSeconds(1)));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor("mailchimp", token), null);

        assertThat(response.getStatusCode()).isEqualTo(410);
    }

    @Test
    void wrongProviderInTheUrlShowsAnInvalidLinkPage() {
        String token = "raw-token-4";
        sessions.save(new SetupSession(hash(token), UserId.generate(), "MAILCHIMP", clock.instant().plusSeconds(600)));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor("lusha", token), null);

        assertThat(response.getStatusCode()).isEqualTo(410);
    }

    private static String hash(String rawToken) {
        return SetupToken.hash(rawToken);
    }
}
