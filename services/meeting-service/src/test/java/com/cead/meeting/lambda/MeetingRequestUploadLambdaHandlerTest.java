package com.cead.meeting.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.document.RegisterDocumentUploadUseCase;
import com.cead.meeting.support.FakeUploadUrlIssuer;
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
import org.junit.jupiter.api.Test;

class MeetingRequestUploadLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-16T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final InMemoryMeetingDocumentRepository documentRepository = new InMemoryMeetingDocumentRepository();

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void missingEntitlementReturns403() {
        UserId userId = UserId.generate();
        var useCase = new RegisterDocumentUploadUseCase(documentRepository, new FakeUploadUrlIssuer(), clock);
        var handler = new MeetingRequestUploadLambdaHandler(useCase, entitlementChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"filename\":\"notes.txt\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
    }

    @Test
    void successfulRequestReturnsAPresignedUploadUrlAndCreatesAPendingRecord() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MEETING", EntitlementStatus.ACTIVE));
        var useCase = new RegisterDocumentUploadUseCase(documentRepository, new FakeUploadUrlIssuer(), clock);
        var handler = new MeetingRequestUploadLambdaHandler(useCase, entitlementChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"filename\":\"notes.txt\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("uploadUrl").contains("documentId");
        assertThat(documentRepository.findByUserId(userId.value())).hasSize(1);
    }

    @Test
    void unsupportedExtensionReturns400() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MEETING", EntitlementStatus.ACTIVE));
        var useCase = new RegisterDocumentUploadUseCase(documentRepository, new FakeUploadUrlIssuer(), clock);
        var handler = new MeetingRequestUploadLambdaHandler(useCase, entitlementChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"filename\":\"data.xlsx\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("UNSUPPORTED_DOCUMENT_TYPE");
    }
}
