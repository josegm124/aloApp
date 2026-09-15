package com.cead.meeting.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.document.DeleteDocumentUseCase;
import com.cead.meeting.application.document.GetDocumentStatusUseCase;
import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.support.FakeOriginalFileStore;
import com.cead.meeting.support.FakeVectorIndexRepository;
import com.cead.meeting.support.InMemoryMeetingDocumentRepository;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** §8's gate at the HTTP handler layer - the same regressions as DocumentOwnershipMultiTenancyTest, but through the real Lambda handlers with an Authorizer-supplied userId. */
class MeetingDocumentOwnershipHttpTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-16T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final InMemoryMeetingDocumentRepository documentRepository = new InMemoryMeetingDocumentRepository();
    private final FakeVectorIndexRepository vectorIndex = new FakeVectorIndexRepository();
    private final FakeOriginalFileStore fileStore = new FakeOriginalFileStore();

    private final UserId userA = UserId.generate();
    private final UserId userB = UserId.generate();

    @BeforeEach
    void seed() {
        entitlements.save(new Entitlement(userA, "MEETING", EntitlementStatus.ACTIVE));
        entitlements.save(new Entitlement(userB, "MEETING", EntitlementStatus.ACTIVE));
        Instant now = clock.instant();
        documentRepository.save(new MeetingDocument("doc-a", userA.value(), "a.txt", "meeting-documents/" + userA.value() + "/doc-a/a.txt", DocumentStatus.READY, null, 1, now, now));
        fileStore.put("meeting-documents/" + userA.value() + "/doc-a/a.txt", "a".getBytes());
    }

    private APIGatewayProxyRequestEvent eventFor(String userId, String documentId) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withPathParameters(Map.of("documentId", documentId));
    }

    @Test
    void userBGets404ForUserAsDocumentStatusNeverASuccessfulLeak() {
        var handler = new MeetingDocumentStatusLambdaHandler(new GetDocumentStatusUseCase(documentRepository), entitlementChecker);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userB.value(), "doc-a"), null);

        assertThat(response.getStatusCode()).isEqualTo(404);
        assertThat(response.getBody()).contains("DOCUMENT_NOT_FOUND");
    }

    @Test
    void userACanFetchOwnDocumentStatus() {
        var handler = new MeetingDocumentStatusLambdaHandler(new GetDocumentStatusUseCase(documentRepository), entitlementChecker);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userA.value(), "doc-a"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("doc-a").contains("READY");
    }

    @Test
    void userBCannotDeleteUserAsDocumentAndItSurvivesIntact() {
        var handler =
                new MeetingDeleteDocumentLambdaHandler(
                        new DeleteDocumentUseCase(documentRepository, vectorIndex, fileStore), entitlementChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userB.value(), "doc-a"), null);

        assertThat(response.getStatusCode()).isEqualTo(404);
        assertThat(documentRepository.findByUserIdAndDocumentId(userA.value(), "doc-a")).isPresent();
        assertThat(fileStore.deletedKeys).isEmpty();
    }

    @Test
    void userACanDeleteOwnDocument() {
        var handler =
                new MeetingDeleteDocumentLambdaHandler(
                        new DeleteDocumentUseCase(documentRepository, vectorIndex, fileStore), entitlementChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userA.value(), "doc-a"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(documentRepository.findByUserIdAndDocumentId(userA.value(), "doc-a")).isEmpty();
    }
}
