package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.setup.CompleteIntegrationSetupUseCase;
import com.cead.platform.application.setup.IntegrationSetupCompleted;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.setup.InvalidSetupSessionException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * {@code POST /integrations/{provider}/setup/{token}} - the other half of the deliberately public
 * setup page (see {@link IntegrationSetupPageLambdaHandler}'s javadoc for why no Bearer token is
 * involved here). The submitted {@code apiKey} form field is the only place in this whole flow the
 * raw provider credential ever appears - it is validated non-blank before the token is ever
 * touched (an empty-field mistake should not burn the user's one-time link), then handed straight
 * to {@link CompleteIntegrationSetupUseCase} and never logged, echoed, or otherwise retained here.
 */
public class CompleteIntegrationSetupLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final CompleteIntegrationSetupUseCase useCase;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public CompleteIntegrationSetupLambdaHandler() {
        this(new PlatformDependencies());
    }

    private CompleteIntegrationSetupLambdaHandler(PlatformDependencies dependencies) {
        this(dependencies.completeIntegrationSetupUseCase, dependencies.auditRepository, Clock.systemUTC());
    }

    CompleteIntegrationSetupLambdaHandler(
            CompleteIntegrationSetupUseCase useCase, AuditRepository auditRepository, Clock clock) {
        this.useCase = useCase;
        this.auditRepository = auditRepository;
        this.clock = clock;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        Instant startedAt = clock.instant();
        String provider = event.getPathParameters() == null ? null : event.getPathParameters().get("provider");
        String token = event.getPathParameters() == null ? null : event.getPathParameters().get("token");
        if (provider == null || token == null) {
            return LambdaResponses.html(410, SetupPageHtml.invalidLink());
        }

        String apiKey = formField(event, "apiKey");
        if (apiKey == null || apiKey.isBlank()) {
            // Deliberately does not call the use case at all - the token stays unconsumed so the
            // user can retry on the same page.
            return LambdaResponses.html(400, SetupPageHtml.validationError("Please enter an API key."));
        }

        try {
            IntegrationSetupCompleted result = useCase.execute(provider, token, apiKey);
            auditRepository.record(
                    LambdaAudit.of(
                            result.userId().value(), "exec_" + UUID.randomUUID(), "PLATFORM", "complete_setup_session", true, null, startedAt, clock));
            return LambdaResponses.html(200, SetupPageHtml.success(result.provider()));
        } catch (InvalidSetupSessionException e) {
            return LambdaResponses.html(410, SetupPageHtml.invalidLink());
        }
    }

    private static String formField(APIGatewayProxyRequestEvent event, String name) {
        String body = event.getBody();
        if (body == null) {
            return null;
        }
        if (Boolean.TRUE.equals(event.getIsBase64Encoded())) {
            body = new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8);
        }
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            if (!decode(key).equals(name)) {
                continue;
            }
            return eq < 0 ? "" : decode(pair.substring(eq + 1));
        }
        return null;
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException e) {
            // UTF-8 is a mandatory JDK charset (JLS platform requirement) - this cannot happen.
            throw new IllegalStateException("UTF-8 unavailable", e);
        }
    }
}
