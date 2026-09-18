package com.cead.gcpterraform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gcpterraform.application.TerraformValidationResult;
import com.cead.gcpterraform.application.ValidateGeneratedTerraformUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageCheckResult;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.response.UsageInfo;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * {@code validate_generated_terraform}: the final gate before the LLM may hand {@code .tf} files to
 * the user - the one business deliverable this product produces, so it is the one route metered
 * against the aloApp monthly usage quota (reserve/release semantics, reused unchanged from
 * {@code LushaSearchLambdaHandler}). The two upstream routes (catalog lookup, iterative completeness
 * checks) are both non-metered by design - see their own handlers' javadoc.
 */
public class ValidateGeneratedTerraformLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "GCP_TERRAFORM";

    private final ValidateGeneratedTerraformUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public ValidateGeneratedTerraformLambdaHandler() {
        this(
                GcpTerraformLambdaContext.bean(ValidateGeneratedTerraformUseCase.class),
                GcpTerraformLambdaContext.bean(EntitlementChecker.class),
                GcpTerraformLambdaContext.bean(UsageChecker.class),
                GcpTerraformLambdaContext.bean(AuditRepository.class),
                GcpTerraformLambdaContext.bean("platformClock", Clock.class));
    }

    ValidateGeneratedTerraformLambdaHandler(
            ValidateGeneratedTerraformUseCase useCase,
            EntitlementChecker entitlementChecker,
            UsageChecker usageChecker,
            AuditRepository auditRepository,
            Clock clock) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
        this.usageChecker = usageChecker;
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
        UsageCheckResult usage = null;
        try {
            userIdValue = GcpTerraformAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            entitlementChecker.requireAccess(userId, PRODUCT);
            usage = usageChecker.reserve(userId, PRODUCT);

            ValidateGeneratedTerraformLambdaRequest request;
            try {
                request =
                        GcpTerraformLambdaJson.MAPPER.readValue(
                                event.getBody() == null || event.getBody().isBlank() ? "{}" : event.getBody(),
                                ValidateGeneratedTerraformLambdaRequest.class);
            } catch (Exception e) {
                throw new MalformedRequestException(e);
            }

            TerraformValidationResult result = useCase.execute(request.toCommand());
            executionId = "exec_" + UUID.randomUUID();
            success = true;
            List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
            return GcpTerraformLambdaResponses.success(result, UsageInfo.from(usage), warnings, executionId);
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = GcpTerraformLambdaResponses.errorCodeFor(e);
            return GcpTerraformLambdaResponses.mapException(e, executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null && executionId != null) {
                auditRepository.record(
                        LambdaAudit.of(userIdValue, executionId, PRODUCT, "validate_generated_terraform", success, errorCode, startedAt, clock));
            }
        }
    }
}
