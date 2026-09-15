package com.cead.meeting.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.query.AskMeetingQuestionUseCase;
import com.cead.meeting.application.query.RealMeetingPromptBuilder;
import com.cead.meeting.domain.chunk.IndexedChunk;
import com.cead.meeting.support.FakeEmbeddingProvider;
import com.cead.meeting.support.FakeMeetingLlmClient;
import com.cead.meeting.support.FakeVectorIndexRepository;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FixedUsageLimitProvider;
import com.cead.platform.support.FixedUsagePeriodProvider;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryUsageCounterRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MeetingAskLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-16T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker =
            new UsageChecker(usageCounters, new FixedUsageLimitProvider(200), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final FakeVectorIndexRepository vectorIndex = new FakeVectorIndexRepository();

    private MeetingAskLambdaHandler handlerWith(AskMeetingQuestionUseCase useCase) {
        return new MeetingAskLambdaHandler(useCase, entitlementChecker, usageChecker, audit, clock);
    }

    private AskMeetingQuestionUseCase realUseCase() {
        return new AskMeetingQuestionUseCase(new FakeEmbeddingProvider(), vectorIndex, new RealMeetingPromptBuilder(), new FakeMeetingLlmClient());
    }

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    @Test
    void missingEntitlementReturns403AndNeverReservesUsage() {
        UserId userId = UserId.generate();
        var handler = handlerWith(realUseCase());

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"question\":\"hi\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
        assertThat(usageCounters.getUsed(userId, "MEETING", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void successfulAskIncrementsUsageExactlyOnceAndReturnsTheAnswer() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MEETING", EntitlementStatus.ACTIVE));
        var handler = handlerWith(realUseCase());

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"question\":\"what did we decide?\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"success\":true").contains("fake answer");
        assertThat(usageCounters.getUsed(userId, "MEETING", "TEST-PERIOD-1")).isEqualTo(1);
    }

    @Test
    void usageLimitExceededReturns429() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MEETING", EntitlementStatus.ACTIVE));
        UsageChecker oneCallLimit = new UsageChecker(new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(1), new FixedUsagePeriodProvider());
        var handler = new MeetingAskLambdaHandler(realUseCase(), entitlementChecker, oneCallLimit, audit, clock);

        handler.handleRequest(eventFor(userId.value(), "{\"question\":\"q1\"}"), null);
        APIGatewayProxyResponseEvent second = handler.handleRequest(eventFor(userId.value(), "{\"question\":\"q2\"}"), null);

        assertThat(second.getStatusCode()).isEqualTo(429);
        assertThat(second.getBody()).contains("USAGE_LIMIT_EXCEEDED");
    }

    @Test
    void aBlankQuestionReleasesTheReservationAndCountsAsFailure() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MEETING", EntitlementStatus.ACTIVE));
        var handler = handlerWith(realUseCase());

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"question\":\"\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(usageCounters.getUsed(userId, "MEETING", "TEST-PERIOD-1")).isZero();
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).success()).isFalse();
    }

    @Test
    void userACanOnlyRetrieveOwnDocumentsThroughTheRealHttpFlow() {
        UserId userA = UserId.generate();
        UserId userB = UserId.generate();
        entitlements.save(new Entitlement(userA, "MEETING", EntitlementStatus.ACTIVE));
        entitlements.save(new Entitlement(userB, "MEETING", EntitlementStatus.ACTIVE));
        vectorIndex.index(
                java.util.List.of(
                        new IndexedChunk("a-1", userA.value(), "doc-a", 0, "User A private content", new float[] {1f}, "a.txt", Instant.now())));
        vectorIndex.index(
                java.util.List.of(
                        new IndexedChunk("b-1", userB.value(), "doc-b", 0, "User B private content", new float[] {1f}, "b.txt", Instant.now())));
        var handler = handlerWith(realUseCase());

        handler.handleRequest(eventFor(userA.value(), "{\"question\":\"what is in my document?\"}"), null);
        assertThat(vectorIndex.lastSearchUserId).isEqualTo(userA.value());

        handler.handleRequest(eventFor(userB.value(), "{\"question\":\"what is in my document?\"}"), null);
        assertThat(vectorIndex.lastSearchUserId).isEqualTo(userB.value());
    }
}
