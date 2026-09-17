package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.PortalSessionRequest;
import com.cead.platform.api.dto.PortalSessionResponse;
import com.cead.platform.application.billing.CreatePortalSessionUseCase;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code POST /billing/portal} - Stripe-hosted self-service subscription management (cancel,
 * payment method, invoices), never built manually (stripe-best-practices). Protected by the
 * TokenAuthorizer.
 *
 * <p>{@code returnUrl} is validated against {@link com.cead.platform.application.billing.AllowedRedirectOrigins}
 * before ever reaching Stripe - closes the open-redirect gap this javadoc used to flag as
 * pending (found during Web V1's first live use, fixed alongside {@code successUrl}/
 * {@code cancelUrl} on the checkout route).
 */
public class CreatePortalSessionLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String ACTION = "create_portal_session";

    private final CreatePortalSessionUseCase useCase;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public CreatePortalSessionLambdaHandler() {
        this(new PlatformDependencies());
    }

    private CreatePortalSessionLambdaHandler(PlatformDependencies dependencies) {
        this(dependencies.createPortalSessionUseCase, dependencies.auditRepository, Clock.systemUTC());
    }

    CreatePortalSessionLambdaHandler(CreatePortalSessionUseCase useCase, AuditRepository auditRepository, Clock clock) {
        this.useCase = useCase;
        this.auditRepository = auditRepository;
        this.clock = clock;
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

            PortalSessionRequest request = LambdaJson.MAPPER.readValue(event.getBody(), PortalSessionRequest.class);
            String portalUrl = useCase.execute(userId, request.returnUrl());

            success = true;
            return LambdaResponses.ok(new PortalSessionResponse(portalUrl));
        } catch (RuntimeException e) {
            errorCode = LambdaResponses.errorCodeFor(e);
            return LambdaResponses.mapException(e);
        } catch (Exception e) {
            errorCode = "VALIDATION_ERROR";
            return LambdaResponses.error(400, "VALIDATION_ERROR", "Malformed request body.");
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, "BILLING", ACTION, success, errorCode, startedAt, clock));
            }
        }
    }
}
