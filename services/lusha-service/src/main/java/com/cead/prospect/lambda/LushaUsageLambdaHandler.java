package com.cead.prospect.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.response.ProviderUsageInfo;
import com.cead.prospect.application.lusha.saas.GetLushaCreditUsageUseCase;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import com.cead.prospect.saas.CurrentLushaUser;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * F005 reference vertical slice: {@code GET /lusha/usage}, protected by the API Gateway
 * TokenAuthorizer. Target flow: authenticated userId -&gt; entitlement check -&gt; (inside the
 * reused use case) integration lookup -&gt; Secrets Manager -&gt; live Lusha account-usage call
 * -&gt; structured SaaS response. Deliberately <b>not</b> metered against aloApp's own usage quota
 * - reading the provider's own account balance is an account-management check, not a Lusha
 * business action, mirroring F004's non-metered Gmail account-management routes (accounts/
 * connect/disconnect). No Lusha business logic lives here - see {@link GetLushaCreditUsageUseCase}.
 */
public class LushaUsageLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "LUSHA";

    private final GetLushaCreditUsageUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public LushaUsageLambdaHandler() {
        this(
                LushaLambdaContext.bean(GetLushaCreditUsageUseCase.class),
                LushaLambdaContext.bean(EntitlementChecker.class),
                LushaLambdaContext.bean(AuditRepository.class),
                LushaLambdaContext.bean("platformClock", Clock.class));
    }

    LushaUsageLambdaHandler(
            GetLushaCreditUsageUseCase useCase,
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
        String executionId = "exec_" + UUID.randomUUID();
        boolean success = false;
        String errorCode = null;
        try {
            userIdValue = LushaAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);
            entitlementChecker.requireAccess(userId, PRODUCT);

            CurrentLushaUser.set(userId.value());
            try {
                ProviderCreditUsage usage = useCase.execute();
                success = true;
                return LushaLambdaResponses.successNoUsage(Map.of(), toProviderUsage(usage), executionId);
            } finally {
                CurrentLushaUser.clear();
            }
        } catch (RuntimeException e) {
            errorCode = LushaLambdaResponses.errorCodeFor(e);
            return LushaLambdaResponses.mapException(e, executionId);
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "get_credit_usage", success, errorCode, startedAt, clock));
            }
        }
    }

    private static ProviderUsageInfo toProviderUsage(ProviderCreditUsage usage) {
        return new ProviderUsageInfo(
                PRODUCT,
                usage.creditsTotal(),
                usage.creditsUsed(),
                usage.creditsAvailable(),
                null,
                null,
                null,
                usage.creditScope().name());
    }
}
