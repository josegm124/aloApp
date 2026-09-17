package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.SetupSessionResponse;
import com.cead.platform.application.setup.CreateIntegrationSetupSessionUseCase;
import com.cead.platform.application.setup.SetupSessionCreated;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * {@code POST /integrations/{provider}/setup}, protected by the API Gateway TokenAuthorizer
 * (Stage 4 B3). Mints a link and hands it back as JSON - never returns or logs the provider
 * credential, since it never sees one; {@link com.cead.platform.application.setup.CompleteIntegrationSetupUseCase}
 * (behind the public setup-page routes) is the only place that ever touches the submitted value.
 */
public class CreateIntegrationSetupSessionLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String ACTION = "create_setup_session";

    private final CreateIntegrationSetupSessionUseCase useCase;
    private final AuditRepository auditRepository;
    private final Clock clock;
    private final String setupBaseUrl;

    public CreateIntegrationSetupSessionLambdaHandler() {
        this(new PlatformDependencies());
    }

    private CreateIntegrationSetupSessionLambdaHandler(PlatformDependencies dependencies) {
        this(
                dependencies.createIntegrationSetupSessionUseCase,
                dependencies.auditRepository,
                Clock.systemUTC(),
                System.getenv("SETUP_BASE_URL"));
    }

    CreateIntegrationSetupSessionLambdaHandler(
            CreateIntegrationSetupSessionUseCase useCase,
            AuditRepository auditRepository,
            Clock clock,
            String setupBaseUrl) {
        this.useCase = useCase;
        this.auditRepository = auditRepository;
        this.clock = clock;
        this.setupBaseUrl = setupBaseUrl;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        Instant startedAt = clock.instant();
        String userIdValue = null;
        String executionId = "exec_" + UUID.randomUUID();
        boolean success = false;
        String errorCode = null;
        try {
            userIdValue = AuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            String provider = event.getPathParameters() == null ? null : event.getPathParameters().get("provider");
            SetupSessionCreated created = useCase.execute(userId, provider);

            String setupUrl =
                    setupBaseUrl + "/" + created.provider().toLowerCase(Locale.ROOT) + "/setup/" + created.rawToken();
            success = true;
            return LambdaResponses.ok(new SetupSessionResponse(setupUrl));
        } catch (RuntimeException e) {
            errorCode = LambdaResponses.errorCodeFor(e);
            return LambdaResponses.mapException(e);
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, "PLATFORM", ACTION, success, errorCode, startedAt, clock));
            }
        }
    }
}
