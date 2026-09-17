package com.cead.meeting.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.document.RegisterDocumentUploadUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code POST /meeting/documents}: step 1 of upload (§9) - creates the PENDING document record and
 * returns a presigned S3 URL. Not metered against the Meeting usage quota (§4 only counts a
 * question that reaches the LLM), but still entitlement-gated.
 */
public class MeetingRequestUploadLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "MEETING";

    private final RegisterDocumentUploadUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public MeetingRequestUploadLambdaHandler() {
        MeetingDependencies deps = new MeetingDependencies();
        this.useCase = deps.registerDocumentUploadUseCase;
        this.entitlementChecker = deps.entitlementChecker;
        this.auditRepository = deps.auditRepository;
        this.clock = deps.clock;
    }

    MeetingRequestUploadLambdaHandler(
            RegisterDocumentUploadUseCase useCase, EntitlementChecker entitlementChecker, AuditRepository auditRepository, Clock clock) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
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
        try {
            userIdValue = MeetingAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);
            entitlementChecker.requireAccess(userId, PRODUCT);

            MeetingRequestUploadLambdaRequest request =
                    MeetingLambdaJson.MAPPER.readValue(event.getBody(), MeetingRequestUploadLambdaRequest.class);

            RegisterDocumentUploadUseCase.RegisterDocumentUploadResult result = useCase.execute(userId.value(), request.filename());
            executionId = "exec_" + UUID.randomUUID();
            success = true;
            return MeetingLambdaResponses.successNoUsage(MeetingUploadResponse.from(result), executionId);
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = MeetingLambdaResponses.errorCodeFor(e);
            return MeetingLambdaResponses.mapException(e, executionId);
        } catch (Exception e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = MeetingLambdaResponses.errorCodeFor(new MalformedRequestException(e));
            return MeetingLambdaResponses.mapException(new MalformedRequestException(e), executionId);
        } finally {
            if (userIdValue != null && executionId != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, PRODUCT, "request_upload", success, errorCode, startedAt, clock));
            }
        }
    }
}
