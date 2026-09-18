package com.cead.gcpterraform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gcpterraform.application.InfrastructureValidationResult;
import com.cead.gcpterraform.application.ValidateGcpInfrastructureRequestUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code validate_gcp_infrastructure_request}: the backend's completeness authority, called
 * repeatedly in an iterative conversational loop as the LLM gathers requirements from the user (see
 * the module README for the full flow). Entitlement-gated, but deliberately <b>not</b> usage-metered
 * - metering a route the spec's own design calls many times per single infrastructure request would
 * burn a user's monthly quota on back-and-forth clarification alone, before any Terraform is ever
 * generated. Only {@link ValidateGeneratedTerraformLambdaHandler}, the final deliverable gate, is
 * metered.
 */
public class ValidateGcpInfrastructureRequestLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "GCP_TERRAFORM";

    private final ValidateGcpInfrastructureRequestUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public ValidateGcpInfrastructureRequestLambdaHandler() {
        this(
                GcpTerraformLambdaContext.bean(ValidateGcpInfrastructureRequestUseCase.class),
                GcpTerraformLambdaContext.bean(EntitlementChecker.class),
                GcpTerraformLambdaContext.bean(AuditRepository.class),
                GcpTerraformLambdaContext.bean("platformClock", Clock.class));
    }

    ValidateGcpInfrastructureRequestLambdaHandler(
            ValidateGcpInfrastructureRequestUseCase useCase,
            EntitlementChecker entitlementChecker,
            AuditRepository auditRepository,
            Clock clock) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
        this.auditRepository = auditRepository;
        this.clock = clock;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        Instant startedAt = clock.instant();
        String userIdValue = null;
        String executionId = null;
        boolean success = false;
        String errorCode = null;
        try {
            userIdValue = GcpTerraformAuthorizerContext.userId(event);
            entitlementChecker.requireAccess(new UserId(userIdValue), PRODUCT);

            ValidateGcpInfrastructureRequestLambdaRequest request;
            try {
                request =
                        GcpTerraformLambdaJson.MAPPER.readValue(
                                event.getBody() == null || event.getBody().isBlank() ? "{}" : event.getBody(),
                                ValidateGcpInfrastructureRequestLambdaRequest.class);
            } catch (Exception e) {
                throw new MalformedRequestException(e);
            }

            InfrastructureValidationResult result = useCase.execute(request.toCommand());
            executionId = "exec_" + UUID.randomUUID();
            success = true;
            return GcpTerraformLambdaResponses.successNoUsage(result, executionId);
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = GcpTerraformLambdaResponses.errorCodeFor(e);
            return GcpTerraformLambdaResponses.mapException(e, executionId);
        } finally {
            if (userIdValue != null && executionId != null) {
                auditRepository.record(
                        LambdaAudit.of(
                                userIdValue, executionId, PRODUCT, "validate_gcp_infrastructure_request", success, errorCode, startedAt, clock));
            }
        }
    }
}
