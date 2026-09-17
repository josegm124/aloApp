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
import com.cead.prospect.application.lusha.saas.LushaRevealResult;
import com.cead.prospect.application.lusha.saas.RevealContactsUseCase;
import com.cead.prospect.saas.CurrentLushaUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * F005 reference vertical slice: {@code POST /lusha/reveal}, protected by the API Gateway
 * TokenAuthorizer. The one route that actually spends Lusha credits - {@link RevealContactsUseCase}
 * (reused unchanged) enforces confirmation, {@code maxCredits}, and live provider-credit
 * availability before ever calling Lusha; any failure there - including every new F005 credit
 * guardrail - is a normal failed business execution and releases the aloApp usage reservation,
 * exactly like a downstream provider failure already does for Mailchimp/Gmail (F004A).
 */
public class LushaRevealLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "LUSHA";

    private final RevealContactsUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public LushaRevealLambdaHandler() {
        this(
                LushaLambdaContext.bean(RevealContactsUseCase.class),
                LushaLambdaContext.bean(EntitlementChecker.class),
                LushaLambdaContext.bean(UsageChecker.class),
                LushaLambdaContext.bean(AuditRepository.class),
                LushaLambdaContext.bean("platformClock", Clock.class));
    }

    LushaRevealLambdaHandler(
            RevealContactsUseCase useCase,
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
            usage = usageChecker.reserve(userId, PRODUCT);

            LushaRevealLambdaRequest request =
                    LushaLambdaJson.MAPPER.readValue(
                            event.getBody() == null || event.getBody().isBlank() ? "{}" : event.getBody(),
                            LushaRevealLambdaRequest.class);

            CurrentLushaUser.set(userId.value());
            try {
                LushaRevealResult result = useCase.execute(request.toCommand());
                executionId = "exec_" + UUID.randomUUID();
                success = true;
                List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
                ProviderUsageInfo providerUsage =
                        new ProviderUsageInfo(
                                PRODUCT,
                                null,
                                null,
                                null,
                                (long) result.estimatedCredits(),
                                (long) result.creditsCharged(),
                                result.creditsRemaining(),
                                result.creditScope().name());
                return LushaLambdaResponses.success(
                        LushaRevealLambdaData.from(result), UsageInfo.from(usage), providerUsage, warnings, executionId);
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
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "reveal_contacts", success, errorCode, startedAt, clock));
            }
        }
    }
}
