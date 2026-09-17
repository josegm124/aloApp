package com.cead.gmail.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.ConnectGmailAccountResult;
import com.cead.gmail.application.ConnectGmailAccountUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code POST /gmail/accounts/connect}, protected by the API Gateway TokenAuthorizer - this is
 * what ties the OAuth flow to the authenticated aloApp session (F004 §6): only an authenticated
 * caller can mint a connect {@code state}, and that state is what the later, unauthenticated
 * callback trusts to recover the correct {@code userId}. Entitlement-gated, not usage-metered -
 * this never calls the Gmail Data API.
 */
public class ConnectGmailAccountLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "GMAIL";

    private final ConnectGmailAccountUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public ConnectGmailAccountLambdaHandler() {
        this(
                GmailLambdaContext.bean(ConnectGmailAccountUseCase.class),
                GmailLambdaContext.bean(EntitlementChecker.class),
                GmailLambdaContext.bean(AuditRepository.class),
                GmailLambdaContext.bean(Clock.class));
    }

    ConnectGmailAccountLambdaHandler(
            ConnectGmailAccountUseCase useCase,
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

            ConnectGmailAccountResult result = useCase.execute(userId);
            success = true;
            // The state value itself is never returned - only Google's redirect needs it, already
            // embedded in authorizationUrl.
            return GmailLambdaResponses.success(
                    Map.of("authorizationUrl", result.authorizationUrl()), null, List.of(), executionId);
        } catch (RuntimeException e) {
            errorCode = GmailLambdaResponses.errorCodeFor(e);
            return GmailLambdaResponses.mapException(e, executionId);
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "connect_start", success, errorCode, startedAt, clock));
            }
        }
    }
}
