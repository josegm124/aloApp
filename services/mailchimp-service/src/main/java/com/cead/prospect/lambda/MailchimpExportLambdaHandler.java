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
import com.cead.platform.response.UsageInfo;
import com.cead.prospect.application.mailchimp.ExportMailchimpCampaignsUseCase;
import com.cead.prospect.application.mailchimp.MailchimpExportResult;
import com.cead.prospect.saas.CurrentMailchimpUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * F003 reference vertical slice: {@code POST /mailchimp/export}, protected by the API Gateway
 * TokenAuthorizer. Target flow: authenticated userId -&gt; entitlement check -&gt; usage check
 * -&gt; (inside the reused use case) integration lookup -&gt; Secrets Manager -&gt; Mailchimp API
 * -&gt; structured SaaS response -&gt; executionId. No Mailchimp business logic lives here - see
 * {@link ExportMailchimpCampaignsUseCase}, reused unchanged.
 */
public class MailchimpExportLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "MAILCHIMP";

    private final ExportMailchimpCampaignsUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public MailchimpExportLambdaHandler() {
        this(
                MailchimpLambdaContext.bean(ExportMailchimpCampaignsUseCase.class),
                MailchimpLambdaContext.bean(EntitlementChecker.class),
                MailchimpLambdaContext.bean(UsageChecker.class),
                MailchimpLambdaContext.bean(AuditRepository.class),
                MailchimpLambdaContext.bean("platformClock", Clock.class));
    }

    MailchimpExportLambdaHandler(
            ExportMailchimpCampaignsUseCase useCase,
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
            userIdValue = AuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            entitlementChecker.requireAccess(userId, PRODUCT);
            // F004A: reserve, not increment - this is the atomic, race-free quota gate. If
            // anything below fails, the outer finally releases this reservation so only a
            // successful business execution ends up consuming it.
            usage = usageChecker.reserve(userId, PRODUCT);

            MailchimpExportLambdaRequest request =
                    LambdaJson.MAPPER.readValue(
                            event.getBody() == null || event.getBody().isBlank() ? "{}" : event.getBody(),
                            MailchimpExportLambdaRequest.class);

            CurrentMailchimpUser.set(userId.value());
            try {
                MailchimpExportResult result = useCase.execute(request.toCommand());
                executionId = result.executionId().value();
                success = true;
                List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
                return MailchimpLambdaResponses.success(
                        MailchimpExportData.from(result), UsageInfo.from(usage), warnings, executionId);
            } finally {
                CurrentMailchimpUser.clear();
            }
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = MailchimpLambdaResponses.errorCodeFor(e);
            return MailchimpLambdaResponses.mapException(e, executionId);
        } catch (Exception e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = MailchimpLambdaResponses.errorCodeFor(new MalformedRequestException(e));
            return MailchimpLambdaResponses.mapException(new MalformedRequestException(e), executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null && executionId != null) {
                auditRepository.record(
                        LambdaAudit.of(userIdValue, executionId, PRODUCT, "export", success, errorCode, startedAt, clock));
            }
        }
    }
}
