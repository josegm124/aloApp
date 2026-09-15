package com.cead.meeting.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.document.ListDocumentsUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.user.UserId;
import java.util.List;
import java.util.UUID;

/** {@code GET /meeting/documents}: only ever returns the authenticated caller's own documents (§8). */
public class MeetingListDocumentsLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "MEETING";

    private final ListDocumentsUseCase useCase;
    private final EntitlementChecker entitlementChecker;

    public MeetingListDocumentsLambdaHandler() {
        MeetingDependencies deps = new MeetingDependencies();
        this.useCase = deps.listDocumentsUseCase;
        this.entitlementChecker = deps.entitlementChecker;
    }

    MeetingListDocumentsLambdaHandler(ListDocumentsUseCase useCase, EntitlementChecker entitlementChecker) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        String executionId = "exec_" + UUID.randomUUID();
        try {
            UserId userId = new UserId(MeetingAuthorizerContext.userId(event));
            entitlementChecker.requireAccess(userId, PRODUCT);

            List<MeetingDocumentResponse> documents = useCase.execute(userId.value()).stream().map(MeetingDocumentResponse::from).toList();
            return MeetingLambdaResponses.successNoUsage(documents, executionId);
        } catch (RuntimeException e) {
            return MeetingLambdaResponses.mapException(e, executionId);
        }
    }
}
