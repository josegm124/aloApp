package com.cead.gmail.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.CompleteGmailOAuthResult;
import com.cead.gmail.application.CompleteGmailOAuthUseCase;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code GET/POST /gmail/oauth/callback} - deliberately the one Gmail route NOT behind the API
 * Gateway TokenAuthorizer (F004 §6): Google's redirect is an unauthenticated browser request that
 * cannot carry a Bearer access token. Security instead comes from the single-use, short-lived
 * {@code state} value {@link com.cead.gmail.application.ConnectGmailAccountUseCase} minted for an
 * already-authenticated aloApp session - this is what F001's auth model stays untouched by.
 */
public class GmailOAuthCallbackLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "GMAIL";

    private final CompleteGmailOAuthUseCase useCase;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public GmailOAuthCallbackLambdaHandler() {
        this(
                GmailLambdaContext.bean(CompleteGmailOAuthUseCase.class),
                GmailLambdaContext.bean(AuditRepository.class),
                GmailLambdaContext.bean(Clock.class));
    }

    GmailOAuthCallbackLambdaHandler(CompleteGmailOAuthUseCase useCase, AuditRepository auditRepository, Clock clock) {
        this.useCase = useCase;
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
            String code = GmailLambdaRequests.queryParam(event, "code");
            String state = GmailLambdaRequests.queryParam(event, "state");
            if (code == null || code.isBlank() || state == null || state.isBlank()) {
                throw new MalformedRequestException("code and state query parameters are both required.");
            }

            CompleteGmailOAuthResult result = useCase.execute(code, state);
            userIdValue = result.userId().value();
            success = true;
            return GmailLambdaResponses.success(Map.of("connectedEmail", result.connectedEmail()), null, List.of(), executionId);
        } catch (RuntimeException e) {
            errorCode = GmailLambdaResponses.errorCodeFor(e);
            return GmailLambdaResponses.mapException(e, executionId);
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "oauth_callback", success, errorCode, startedAt, clock));
            }
        }
    }
}
