package com.cead.meeting.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.document.DeleteDocumentUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** {@code DELETE /meeting/documents/{documentId}}: removes chunks, original file, and metadata - ownership enforced the same way as {@link MeetingDocumentStatusLambdaHandler} (§8). */
public class MeetingDeleteDocumentLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "MEETING";

    private final DeleteDocumentUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public MeetingDeleteDocumentLambdaHandler() {
        MeetingDependencies deps = new MeetingDependencies();
        this.useCase = deps.deleteDocumentUseCase;
        this.entitlementChecker = deps.entitlementChecker;
        this.auditRepository = deps.auditRepository;
        this.clock = deps.clock;
    }

    MeetingDeleteDocumentLambdaHandler(
            DeleteDocumentUseCase useCase, EntitlementChecker entitlementChecker, AuditRepository auditRepository, Clock clock) {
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
            userIdValue = MeetingAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);
            entitlementChecker.requireAccess(userId, PRODUCT);

            String documentId = event.getPathParameters() == null ? null : event.getPathParameters().get("documentId");
            useCase.execute(userId.value(), documentId);
            success = true;
            return MeetingLambdaResponses.successNoUsage(Map.of("documentId", documentId, "deleted", true), executionId);
        } catch (RuntimeException e) {
            errorCode = MeetingLambdaResponses.errorCodeFor(e);
            return MeetingLambdaResponses.mapException(e, executionId);
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "delete_document", success, errorCode, startedAt, clock));
            }
        }
    }
}
