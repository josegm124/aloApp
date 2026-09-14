package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.PortalSessionRequest;
import com.cead.platform.api.dto.PortalSessionResponse;
import com.cead.platform.application.billing.CreatePortalSessionUseCase;
import com.cead.platform.domain.audit.AuditRecord;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.util.UUID;

/**
 * {@code POST /billing/portal} - Stripe-hosted self-service subscription management (cancel,
 * payment method, invoices), never built manually (stripe-best-practices). Protected by the
 * TokenAuthorizer.
 *
 * <p>{@code returnUrl} is presently client-supplied with no allowlist - Web V1 (Block D) doesn't
 * exist yet to fix this to a known origin. Revisit before launch: an unvalidated redirect target
 * is an open-redirect risk once real users (not just this project's own DEV testing) reach this
 * route - see EPCC_PLAN.md's release-hardening checklist (I3).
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
        String userIdValue = null;
        String executionId = "exec_" + UUID.randomUUID();
        boolean success = false;
        try {
            userIdValue = AuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            PortalSessionRequest request = LambdaJson.MAPPER.readValue(event.getBody(), PortalSessionRequest.class);
            String portalUrl = useCase.execute(userId, request.returnUrl());

            success = true;
            return LambdaResponses.ok(new PortalSessionResponse(portalUrl));
        } catch (RuntimeException e) {
            return LambdaResponses.mapException(e);
        } catch (Exception e) {
            return LambdaResponses.error(400, "VALIDATION_ERROR", "Malformed request body.");
        } finally {
            if (userIdValue != null) {
                auditRepository.record(new AuditRecord(userIdValue, executionId, "BILLING", ACTION, success, clock.instant()));
            }
        }
    }
}
