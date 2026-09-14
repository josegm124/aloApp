package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.setup.SetupToken;
import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.setup.SetupSessionRepository;
import java.util.Optional;

/**
 * {@code GET /integrations/{provider}/setup/{token}} - deliberately <b>public</b>, same as F004's
 * OAuth callback (Stage 4 B5): this is a real browser navigating to a link, it never carries a
 * Bearer token. The raw setup token in the URL is the only credential this request presents;
 * possessing it is what the flow relies on, not a JWT.
 *
 * <p>A read-only {@link SetupSessionRepository#peek} - never consumes the token - so reloading
 * this page (or a link-preview bot fetching it) does not burn the user's one-time link before they
 * ever submit the form.
 */
public class IntegrationSetupPageLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final SetupSessionRepository setupSessions;

    public IntegrationSetupPageLambdaHandler() {
        this(new PlatformDependencies().setupSessionRepository);
    }

    IntegrationSetupPageLambdaHandler(SetupSessionRepository setupSessions) {
        this.setupSessions = setupSessions;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        String provider = event.getPathParameters() == null ? null : event.getPathParameters().get("provider");
        String token = event.getPathParameters() == null ? null : event.getPathParameters().get("token");

        if (provider == null || token == null) {
            return LambdaResponses.html(410, SetupPageHtml.invalidLink());
        }

        Optional<SetupSession> session = setupSessions.peek(SetupToken.hash(token));
        if (session.isEmpty() || !session.get().provider().equalsIgnoreCase(provider)) {
            return LambdaResponses.html(410, SetupPageHtml.invalidLink());
        }

        return LambdaResponses.html(200, SetupPageHtml.form(provider));
    }
}
