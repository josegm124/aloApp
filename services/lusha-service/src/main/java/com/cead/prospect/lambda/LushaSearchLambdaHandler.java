package com.cead.prospect.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageCheckResult;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.response.ProviderUsageInfo;
import com.cead.platform.response.UsageInfo;
import com.cead.prospect.application.lusha.saas.SearchContactsUseCase;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.saas.CurrentLushaUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * F005 reference vertical slice: {@code POST /lusha/search}, protected by the API Gateway
 * TokenAuthorizer. Target flow: authenticated userId -&gt; entitlement check -&gt; aloApp usage
 * reservation -&gt; (inside the reused use case) integration lookup -&gt; Secrets Manager -&gt;
 * Lusha search -&gt; structured SaaS response with provider billing metadata -&gt; executionId.
 * Search is never assumed free - {@code providerUsage.creditsCharged} carries whatever the
 * provider actually reported for this call. No Lusha business logic lives here - see
 * {@link SearchContactsUseCase}, reused unchanged.
 */
public class LushaSearchLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "LUSHA";

    private final SearchContactsUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public LushaSearchLambdaHandler() {
        this(
                LushaLambdaContext.bean(SearchContactsUseCase.class),
                LushaLambdaContext.bean(EntitlementChecker.class),
                LushaLambdaContext.bean(UsageChecker.class),
                LushaLambdaContext.bean(AuditRepository.class),
                LushaLambdaContext.bean("platformClock", Clock.class));
    }

    LushaSearchLambdaHandler(
            SearchContactsUseCase useCase,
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
            userIdValue = LushaAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            entitlementChecker.requireAccess(userId, PRODUCT);
            // F004A reserve/release semantics, reused unchanged.
            usage = usageChecker.reserve(userId, PRODUCT);

            LushaSearchLambdaRequest request =
                    LushaLambdaJson.MAPPER.readValue(
                            event.getBody() == null || event.getBody().isBlank() ? "{}" : event.getBody(),
                            LushaSearchLambdaRequest.class);

            CurrentLushaUser.set(userId.value());
            try {
                ProspectSearchResult result = useCase.execute(request.toCommand());
                executionId = "exec_" + UUID.randomUUID();
                success = true;
                List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
                ProviderUsageInfo providerUsage =
                        new ProviderUsageInfo(PRODUCT, null, null, null, null, (long) result.creditsCharged(), null, null);
                return LushaLambdaResponses.success(
                        LushaSearchLambdaData.from(result), UsageInfo.from(usage), providerUsage, warnings, executionId);
            } finally {
                CurrentLushaUser.clear();
            }
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = LushaLambdaResponses.errorCodeFor(e);
            return LushaLambdaResponses.mapException(e, executionId);
        } catch (Exception e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = LushaLambdaResponses.errorCodeFor(new MalformedRequestException(e));
            return LushaLambdaResponses.mapException(new MalformedRequestException(e), executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null && executionId != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "search_contacts", success, errorCode, startedAt, clock));
            }
        }
    }
}
