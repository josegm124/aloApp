package com.cead.gmail.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.GmailAccessTokenResolver;
import com.cead.gmail.application.GmailAccountResolver;
import com.cead.gmail.application.GoogleOAuthTokensCodec;
import com.cead.gmail.application.ListEmailsUseCase;
import com.cead.gmail.domain.EmailSummary;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.gmail.support.FakeGoogleOAuthConnectFlow;
import com.cead.gmail.support.StubGmailClient;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FixedUsageLimitProvider;
import com.cead.platform.support.FixedUsagePeriodProvider;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import com.cead.platform.support.InMemoryUsageCounterRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ListEmailsLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker = new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final StubGmailClient gmailClient = new StubGmailClient();
    private final ListEmailsUseCase useCase =
            new ListEmailsUseCase(
                    new GmailAccountResolver(integrations),
                    new GmailAccessTokenResolver(integrations, secrets, new FakeGoogleOAuthConnectFlow(clock), clock),
                    gmailClient);
    private final ListEmailsLambdaHandler handler =
            new ListEmailsLambdaHandler(useCase, entitlementChecker, usageChecker, audit, clock);

    private void connect(UserId userId, String email, String accessToken) {
        String integrationId = GmailIntegrationId.forEmail(email);
        String secretRef = "ref/" + email;
        secrets.store(secretRef, GoogleOAuthTokensCodec.serialize(new GoogleOAuthTokens(accessToken, "r", clock.instant().plus(Duration.ofHours(1)))));
        integrations.save(new IntegrationMetadata(userId, integrationId, "GMAIL", email, secretRef, IntegrationStatus.ACTIVE));
    }

    private APIGatewayProxyRequestEvent eventFor(String userId, Map<String, String> queryParams) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withQueryStringParameters(queryParams);
    }

    @Test
    void activeEntitlementAndUnderLimitReturnsSuccessEnvelopeWithExecutionId() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        connect(userId, "a@example.com", "token-a");
        gmailClient.emailsByAccessToken.put("token-a", List.of(new EmailSummary("1", "t1", "a@example.com", "s", List.of(), "subj", Instant.EPOCH, false, "snip")));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), null), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"success\":true").contains("\"executionId\"").contains("\"usage\"").contains("a@example.com");
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).success()).isTrue();
        assertThat(audit.records().get(0).product()).isEqualTo("GMAIL");
    }

    @Test
    void missingEntitlementReturns403AndIsAudited() {
        UserId userId = UserId.generate();

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), null), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).success()).isFalse();
    }

    @Test
    void inactiveEntitlementReturns403() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.INACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), null), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
    }

    @Test
    void usageLimitExceededReturns429() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        connect(userId, "a@example.com", "token-a");
        UsageChecker oneCallLimit = new UsageChecker(new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(1), new FixedUsagePeriodProvider());
        var handlerWithTightLimit = new ListEmailsLambdaHandler(useCase, entitlementChecker, oneCallLimit, audit, clock);

        handlerWithTightLimit.handleRequest(eventFor(userId.value(), null), null);
        APIGatewayProxyResponseEvent second = handlerWithTightLimit.handleRequest(eventFor(userId.value(), null), null);

        assertThat(second.getStatusCode()).isEqualTo(429);
        assertThat(second.getBody()).contains("USAGE_LIMIT_EXCEEDED");
    }

    @Test
    void accountNotConnectedIsReportedAsAStructuredError() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), null), null);

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(response.getBody()).contains("GMAIL_ACCOUNT_NOT_CONNECTED");
    }

    @Test
    void successfulListIncrementsUsageExactlyOnce() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        connect(userId, "a@example.com", "token-a");
        gmailClient.emailsByAccessToken.put("token-a", List.of(new EmailSummary("1", "t1", "a@example.com", "s", List.of(), "subj", Instant.EPOCH, false, "snip")));

        handler.handleRequest(eventFor(userId.value(), null), null);

        assertThat(usageCounters.getUsed(userId, "GMAIL", "TEST-PERIOD-1")).isEqualTo(1);
    }

    /**
     * Documents an accepted, pre-existing (F004) design point rather than F004A behavior: a
     * per-account provider failure is caught inside MultiAccountEmailSearch and returned as a
     * structured per-account error in an otherwise-normal result, by design, so one broken
     * connected account never blocks the caller's other accounts - see that class's javadoc. That
     * means the business action itself still completes without throwing, so usage IS still
     * consumed here even though zero emails came back for the (only) account. F004A did not
     * change this - only whether a THROWN failure (see the next test) consumes usage.
     */
    @Test
    void aPerAccountProviderFailureIsCaughtInternally_soUsageIsStillConsumed() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        connect(userId, "a@example.com", "token-a");
        gmailClient.deniedForAccessToken = "token-a";

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), null), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("GMAIL_PERMISSION_DENIED");
        assertThat(usageCounters.getUsed(userId, "GMAIL", "TEST-PERIOD-1")).isEqualTo(1);
    }

    @Test
    void accountNotConnectedThrowsBeforeAnyProviderCall_soUsageIsReleased() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), null), null);

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(usageCounters.getUsed(userId, "GMAIL", "TEST-PERIOD-1")).isZero();
    }
}
