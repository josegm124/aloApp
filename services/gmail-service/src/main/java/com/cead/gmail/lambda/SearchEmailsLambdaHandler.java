package com.cead.gmail.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.EmailQueryResult;
import com.cead.gmail.application.SearchEmailsCommand;
import com.cead.gmail.application.SearchEmailsUseCase;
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

/** {@code GET /gmail/search}, protected by the API Gateway TokenAuthorizer. */
public class SearchEmailsLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "GMAIL";

    private final SearchEmailsUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public SearchEmailsLambdaHandler() {
        this(
                GmailLambdaContext.bean(SearchEmailsUseCase.class),
                GmailLambdaContext.bean(EntitlementChecker.class),
                GmailLambdaContext.bean(UsageChecker.class),
                GmailLambdaContext.bean(AuditRepository.class),
                GmailLambdaContext.bean(Clock.class));
    }

    SearchEmailsLambdaHandler(
            SearchEmailsUseCase useCase,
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
            // F004A: reserve, not increment - see ListEmailsLambdaHandler's note. One user action
            // (even a multi-account fan-out inside SearchEmailsUseCase) still reserves exactly one
            // unit here - MultiAccountEmailSearch already fans out internally without touching
            // UsageChecker per account.
            usage = usageChecker.reserve(userId, PRODUCT);

            SearchEmailsCommand command =
                    new SearchEmailsCommand(
                            userId,
                            GmailLambdaRequests.queryParam(event, "account"),
                            GmailLambdaRequests.queryParam(event, "fromDate"),
                            GmailLambdaRequests.queryParam(event, "toDate"),
                            GmailLambdaRequests.booleanQueryParam(event, "unread"),
                            GmailLambdaRequests.queryParam(event, "sender"),
                            GmailLambdaRequests.queryParam(event, "recipient"),
                            GmailLambdaRequests.queryParam(event, "subject"),
                            GmailLambdaRequests.queryParam(event, "keywords"),
                            GmailLambdaRequests.limitQueryParam(event));

            EmailQueryResult result = useCase.execute(command);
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
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "search_emails", success, errorCode, startedAt, clock));
            }
        }
    }
}
