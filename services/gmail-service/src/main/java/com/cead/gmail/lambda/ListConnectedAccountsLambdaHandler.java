package com.cead.gmail.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.ListConnectedAccountsUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * {@code GET /gmail/accounts}, protected by the API Gateway TokenAuthorizer. Entitlement-gated
 * (an active Gmail subscription is required to manage connections at all) but not usage-metered -
 * this never calls the Gmail Data API, only aloApp's own integration metadata.
 */
public class ListConnectedAccountsLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "GMAIL";

    private final ListConnectedAccountsUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public ListConnectedAccountsLambdaHandler() {
        this(
                GmailLambdaContext.bean(ListConnectedAccountsUseCase.class),
                GmailLambdaContext.bean(EntitlementChecker.class),
                GmailLambdaContext.bean(AuditRepository.class),
                GmailLambdaContext.bean(Clock.class));
    }

    ListConnectedAccountsLambdaHandler(
            ListConnectedAccountsUseCase useCase,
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
            userIdValue = GmailAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);
            entitlementChecker.requireAccess(userId, PRODUCT);

            List<ConnectedGmailAccountData> data =
                    useCase.execute(userId).stream().map(ConnectedGmailAccountData::from).toList();
            success = true;
            return GmailLambdaResponses.success(data, null, List.of(), executionId);
        } catch (RuntimeException e) {
            errorCode = GmailLambdaResponses.errorCodeFor(e);
            return GmailLambdaResponses.mapException(e, executionId);
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "list_accounts", success, errorCode, startedAt, clock));
            }
        }
    }
}
