package com.cead.meeting.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.document.ListDocumentsUseCase;
import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.support.InMemoryMeetingDocumentRepository;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryEntitlementRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MeetingListDocumentsLambdaHandlerTest {

    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryMeetingDocumentRepository documentRepository = new InMemoryMeetingDocumentRepository();

    private APIGatewayProxyRequestEvent eventFor(String userId) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext);
    }

    @Test
    void onlyReturnsTheCallersOwnDocuments() {
        UserId userA = UserId.generate();
        UserId userB = UserId.generate();
        entitlements.save(new Entitlement(userA, "MEETING", EntitlementStatus.ACTIVE));
        Instant now = Instant.now();
        documentRepository.save(new MeetingDocument("doc-a", userA.value(), "a.txt", "k1", DocumentStatus.READY, null, 1, now, now));
        documentRepository.save(new MeetingDocument("doc-b", userB.value(), "b.txt", "k2", DocumentStatus.READY, null, 1, now, now));

        var handler = new MeetingListDocumentsLambdaHandler(new ListDocumentsUseCase(documentRepository), entitlementChecker);
        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userA.value()), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("doc-a").doesNotContain("doc-b");
    }
}
