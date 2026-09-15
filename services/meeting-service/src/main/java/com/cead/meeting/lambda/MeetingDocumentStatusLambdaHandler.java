package com.cead.meeting.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.document.GetDocumentStatusUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.user.UserId;
import java.util.UUID;

/** {@code GET /meeting/documents/{documentId}}: ownership is enforced by the repository query itself (§8), never a separate "is this mine" check the caller could bypass. */
public class MeetingDocumentStatusLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "MEETING";

    private final GetDocumentStatusUseCase useCase;
    private final EntitlementChecker entitlementChecker;

    public MeetingDocumentStatusLambdaHandler() {
        MeetingDependencies deps = new MeetingDependencies();
        this.useCase = deps.getDocumentStatusUseCase;
        this.entitlementChecker = deps.entitlementChecker;
    }

    MeetingDocumentStatusLambdaHandler(GetDocumentStatusUseCase useCase, EntitlementChecker entitlementChecker) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        String executionId = "exec_" + UUID.randomUUID();
        try {
            UserId userId = new UserId(MeetingAuthorizerContext.userId(event));
            entitlementChecker.requireAccess(userId, PRODUCT);

            String documentId = event.getPathParameters() == null ? null : event.getPathParameters().get("documentId");
            var document = useCase.execute(userId.value(), documentId);
            return MeetingLambdaResponses.successNoUsage(MeetingDocumentResponse.from(document), executionId);
        } catch (RuntimeException e) {
            return MeetingLambdaResponses.mapException(e, executionId);
        }
    }
}
