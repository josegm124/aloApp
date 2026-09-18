package com.cead.creativedirection.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.creativedirection.application.CreativeFrameworkResult;
import com.cead.creativedirection.application.GetCreativeFrameworkUseCase;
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
 * {@code get_creative_framework}: the one tool this product exposes, and therefore its one billable
 * business action - usage-metered (unlike GCP Terraform's two non-metered preview/iteration tools,
 * there is no separate "cheap" route here to keep free; see the product spec's own §3 "cada MCP
 * debe integrarse al modelo mensual"). Deterministic completion of a creative brief from
 * {@code common-creative-direction}'s catalog - never generates, stores, or evaluates an actual
 * image, and never calls an LLM itself.
 */
public class GetCreativeFrameworkLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "CREATIVE_DIRECTION";

    private final GetCreativeFrameworkUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public GetCreativeFrameworkLambdaHandler() {
        this(
                CreativeDirectionLambdaContext.bean(GetCreativeFrameworkUseCase.class),
                CreativeDirectionLambdaContext.bean(EntitlementChecker.class),
                CreativeDirectionLambdaContext.bean(UsageChecker.class),
                CreativeDirectionLambdaContext.bean(AuditRepository.class),
                CreativeDirectionLambdaContext.bean("platformClock", Clock.class));
    }

    GetCreativeFrameworkLambdaHandler(
            GetCreativeFrameworkUseCase useCase,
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
            userIdValue = CreativeDirectionAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            entitlementChecker.requireAccess(userId, PRODUCT);
            usage = usageChecker.reserve(userId, PRODUCT);

            GetCreativeFrameworkLambdaRequest request;
            try {
                request =
                        CreativeDirectionLambdaJson.MAPPER.readValue(
                                event.getBody() == null || event.getBody().isBlank() ? "{}" : event.getBody(),
                                GetCreativeFrameworkLambdaRequest.class);
            } catch (Exception e) {
                throw new MalformedRequestException(e);
            }

            CreativeFrameworkResult result = useCase.execute(request.toCommand());
            executionId = "exec_" + UUID.randomUUID();
            success = true;
            List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
            return CreativeDirectionLambdaResponses.success(result, UsageInfo.from(usage), warnings, executionId);
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = CreativeDirectionLambdaResponses.errorCodeFor(e);
            return CreativeDirectionLambdaResponses.mapException(e, executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null && executionId != null) {
                auditRepository.record(
                        LambdaAudit.of(userIdValue, executionId, PRODUCT, "get_creative_framework", success, errorCode, startedAt, clock));
            }
        }
    }
}
