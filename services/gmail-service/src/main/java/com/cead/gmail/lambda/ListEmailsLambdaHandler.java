package com.cead.gmail.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.EmailQueryResult;
import com.cead.gmail.application.ListEmailsCommand;
import com.cead.gmail.application.ListEmailsUseCase;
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

/** {@code GET /gmail/messages}, protected by the API Gateway TokenAuthorizer. */
public class ListEmailsLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "GMAIL";

    private final ListEmailsUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public ListEmailsLambdaHandler() {
        this(
                GmailLambdaContext.bean(ListEmailsUseCase.class),
                GmailLambdaContext.bean(EntitlementChecker.class),
                GmailLambdaContext.bean(UsageChecker.class),
                GmailLambdaContext.bean(AuditRepository.class),
                GmailLambdaContext.bean(Clock.class));
    }

    ListEmailsLambdaHandler(
            ListEmailsUseCase useCase,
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
        String executionId = "exec_" + UUID.randomUUID();
        boolean success = false;
        String errorCode = null;
        UsageCheckResult usage = null;
        try {
            userIdValue = GmailAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);
            entitlementChecker.requireAccess(userId, PRODUCT);
            // F004A: reserve, not increment - the outer finally releases this reservation if
            // anything below fails, so only a successful business execution consumes it.
            usage = usageChecker.reserve(userId, PRODUCT);

            String account = GmailLambdaRequests.queryParam(event, "account");
            Boolean unread = GmailLambdaRequests.booleanQueryParam(event, "unread");
            int limit = GmailLambdaRequests.limitQueryParam(event);

            EmailQueryResult result = useCase.execute(new ListEmailsCommand(userId, account, unread, limit));
            success = true;
            List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
            return GmailLambdaResponses.success(EmailQueryResponseData.from(result), UsageInfo.from(usage), warnings, executionId);
        } catch (RuntimeException e) {
            errorCode = GmailLambdaResponses.errorCodeFor(e);
            return GmailLambdaResponses.mapException(e, executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "list_emails", success, errorCode, startedAt, clock));
            }
        }
    }
}
