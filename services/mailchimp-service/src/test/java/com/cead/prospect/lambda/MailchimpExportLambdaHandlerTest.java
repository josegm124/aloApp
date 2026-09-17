package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.secret.SecretStore;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FixedUsageLimitProvider;
import com.cead.platform.support.FixedUsagePeriodProvider;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import com.cead.platform.support.InMemoryUsageCounterRepository;
import com.cead.prospect.application.mailchimp.ExportMailchimpCampaignsUseCase;
import com.cead.prospect.application.mailchimp.MailchimpExportDocumentFactory;
import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.config.MailchimpAudienceDefaultsProperties;
import com.cead.prospect.config.MailchimpHttpClientConfig;
import com.cead.prospect.config.MailchimpProperties;
import com.cead.prospect.domain.dedup.CompanyDeduplicationStrategy;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.dedup.DomainDeduplicationStrategy;
import com.cead.prospect.domain.dedup.EmailDeduplicationStrategy;
import com.cead.prospect.domain.dedup.PhoneDeduplicationStrategy;
import com.cead.prospect.infrastructure.export.ExcelExportService;
import com.cead.prospect.infrastructure.export.ExportFileNameGenerator;
import com.cead.prospect.infrastructure.export.ExportPathResolver;
import com.cead.prospect.infrastructure.http.ProviderErrorTranslator;
import com.cead.prospect.infrastructure.http.RetryExecutor;
import com.cead.prospect.infrastructure.logging.ExecutionLogger;
import com.cead.prospect.infrastructure.mailchimp.MailchimpAudienceMergeFields;
import com.cead.prospect.infrastructure.mailchimp.MailchimpCredentialsResolver;
import com.cead.prospect.infrastructure.mailchimp.MailchimpHttpClient;
import com.cead.prospect.infrastructure.mailchimp.MailchimpResponseMapper;
import com.cead.prospect.saas.CurrentMailchimpUser;
import com.cead.prospect.saas.SaasMailchimpSecretProvider;
import com.cead.prospect.support.StubMailchimpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Covers the handler's own logic (entitlement/usage gating, envelope/error mapping) against a
 * REAL {@link ExportMailchimpCampaignsUseCase} wired with {@code StubMailchimpClient} - the same
 * test double common-mailchimp's own use-case tests use - rather than a re-abstracted stand-in.
 */
class MailchimpExportLambdaHandlerTest {

    @TempDir java.nio.file.Path exportRoot;

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-15T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker =
            new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();

    private ExportMailchimpCampaignsUseCase useCaseFor(StubMailchimpClient client) {
        ExportProperties exportProperties = new ExportProperties(exportRoot.toString(), 5_000);
        ExportPathResolver pathResolver = new ExportPathResolver(exportProperties);
        ExcelExportService exportService =
                new ExcelExportService(pathResolver, new ExportFileNameGenerator(clock), exportProperties);
        Deduplicator deduplicator =
                new Deduplicator(
                        List.of(
                                new EmailDeduplicationStrategy(),
                                new CompanyDeduplicationStrategy(),
                                new DomainDeduplicationStrategy(),
                                new PhoneDeduplicationStrategy()));
        MailchimpProperties properties =
                new MailchimpProperties(
                        Duration.ofSeconds(1), Duration.ofSeconds(1), 100, 0, Duration.ofMillis(1), 10, true, null, 4);
        return new ExportMailchimpCampaignsUseCase(
                client,
                exportService,
                deduplicator,
                new MailchimpExportDocumentFactory(clock),
                properties,
                new ExecutionLogger());
    }

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withBody(body).withRequestContext(requestContext);
    }

    @Test
    void activeEntitlementAndUnderLimitReturnsSuccessEnvelope() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        StubMailchimpClient client = new StubMailchimpClient().withSentCampaign("c1", "First");
        var handler = new MailchimpExportLambdaHandler(useCaseFor(client), entitlementChecker, usageChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{\"campaignId\":\"c1\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"success\":true")
                .contains("\"executionId\"")
                .contains("\"usage\"")
                .contains("\"campaignsExported\":1");
    }

    @Test
    void successfulCallWritesAnAuditRecord() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(
                        useCaseFor(new StubMailchimpClient().withSentCampaign("c1", "First")),
                        entitlementChecker,
                        usageChecker,
                        audit,
                        clock);

        handler.handleRequest(eventFor(userId.value(), "{\"campaignId\":\"c1\"}"), null);

        assertThat(audit.records()).hasSize(1);
        var record = audit.records().get(0);
        assertThat(record.userId()).isEqualTo(userId.value());
        assertThat(record.product()).isEqualTo("MAILCHIMP");
        assertThat(record.action()).isEqualTo("export");
        assertThat(record.success()).isTrue();
        assertThat(record.executionId()).isNotBlank();
        // Release hardening: errorCode is null on success, durationMs is always populated (never
        // negative - AuditRecord's own canonical constructor enforces this).
        assertThat(record.errorCode()).isNull();
        assertThat(record.durationMs()).isGreaterThanOrEqualTo(0L);
    }

    @Test
    void deniedCallIsAlsoAuditedAsAFailure() {
        UserId userId = UserId.generate();
        var handler =
                new MailchimpExportLambdaHandler(
                        useCaseFor(new StubMailchimpClient()), entitlementChecker, usageChecker, audit, clock);

        handler.handleRequest(eventFor(userId.value(), "{}"), null);

        assertThat(audit.records()).hasSize(1);
        var record = audit.records().get(0);
        assertThat(record.success()).isFalse();
        // Release hardening: the same machine-readable code the caller sees in the response body.
        assertThat(record.errorCode()).isEqualTo("ENTITLEMENT_DENIED");
        assertThat(record.durationMs()).isGreaterThanOrEqualTo(0L);
    }

    @Test
    void missingEntitlementReturns403() {
        UserId userId = UserId.generate();
        var handler =
                new MailchimpExportLambdaHandler(useCaseFor(new StubMailchimpClient()), entitlementChecker, usageChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{}"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
    }

    @Test
    void inactiveEntitlementReturns403() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.INACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(useCaseFor(new StubMailchimpClient()), entitlementChecker, usageChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{}"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
    }

    @Test
    void anotherUsersEntitlementDoesNotGrantAccess() {
        UserId owner = UserId.generate();
        UserId intruder = UserId.generate();
        entitlements.save(new Entitlement(owner, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(useCaseFor(new StubMailchimpClient()), entitlementChecker, usageChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(intruder.value(), "{}"), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
    }

    @Test
    void usageLimitExceededReturns429AndDoesNotInvokeMailchimp() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        UsageChecker oneCallLimit =
                new UsageChecker(new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(1), new FixedUsagePeriodProvider());
        StubMailchimpClient client = new StubMailchimpClient().withSentCampaign("c1", "First");
        var handler = new MailchimpExportLambdaHandler(useCaseFor(client), entitlementChecker, oneCallLimit, audit, clock);

        handler.handleRequest(eventFor(userId.value(), "{\"campaignId\":\"c1\"}"), null);
        client.reportCalls.clear();
        APIGatewayProxyResponseEvent second = handler.handleRequest(eventFor(userId.value(), "{\"campaignId\":\"c1\"}"), null);

        assertThat(second.getStatusCode()).isEqualTo(429);
        assertThat(second.getBody()).contains("USAGE_LIMIT_EXCEEDED");
        assertThat(client.reportCalls).isEmpty();
    }

    @Test
    void successfulExportIncrementsUsageExactlyOnce() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(
                        useCaseFor(new StubMailchimpClient().withSentCampaign("c1", "First")),
                        entitlementChecker,
                        usageChecker,
                        audit,
                        clock);

        handler.handleRequest(eventFor(userId.value(), "{\"campaignId\":\"c1\"}"), null);

        assertThat(usageCounters.getUsed(userId, "MAILCHIMP", "TEST-PERIOD-1")).isEqualTo(1);
    }

    @Test
    void downstreamProviderFailureReleasesTheReservation_usageEndsAtZero() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(
                        useCaseFor(new StubMailchimpClient()), entitlementChecker, usageChecker, audit, clock);

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(eventFor(userId.value(), "{\"campaignId\":\"does-not-exist\"}"), null);

        assertThat(response.getStatusCode()).isNotEqualTo(200);
        assertThat(usageCounters.getUsed(userId, "MAILCHIMP", "TEST-PERIOD-1")).isZero();
    }

    @Test
    void malformedRequestBodyReturns400() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(useCaseFor(new StubMailchimpClient()), entitlementChecker, usageChecker, audit, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "not-json"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("VALIDATION_ERROR");
    }

    @Test
    void malformedRequestBodyAlsoReleasesTheReservation() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(useCaseFor(new StubMailchimpClient()), entitlementChecker, usageChecker, audit, clock);

        handler.handleRequest(eventFor(userId.value(), "not-json"), null);

        assertThat(usageCounters.getUsed(userId, "MAILCHIMP", "TEST-PERIOD-1")).isZero();
    }

    // -------------------------------------------------------------------------------------------
    // CurrentMailchimpUser thread-propagation regression (found via this project's Stage 3 MCP
    // smoke test): the real SaasMailchimpSecretProvider + CurrentMailchimpUser chain, not
    // StubMailchimpClient, which bypasses SaaS credential resolution entirely and could not have
    // caught this. A missing integration must produce the identical INTEGRATION_NOT_CONFIGURED
    // response whether or not the request has a campaignId - the two only differ in whether
    // credential resolution happens on the Lambda's own thread (export-all, via the campaign
    // listing call) or on ExportMailchimpCampaignsUseCase's own per-campaign worker thread
    // (export-single, and every individual campaign of export-all too), and that must not change
    // which error code the caller sees.
    // -------------------------------------------------------------------------------------------

    /** Wires the REAL SaaS credential chain - no configured integration, so every credential lookup fails. */
    private ExportMailchimpCampaignsUseCase realSaasUseCaseWithNoIntegration() {
        InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
        SecretStore secretStore = new InMemorySecretStore();
        SaasMailchimpSecretProvider secretProvider = new SaasMailchimpSecretProvider(integrations, secretStore);

        MailchimpProperties properties =
                new MailchimpProperties(
                        java.time.Duration.ofSeconds(1), java.time.Duration.ofSeconds(1), 100, 0,
                        java.time.Duration.ofMillis(1), 10, true, null, 4);
        MailchimpAudienceDefaultsProperties audienceDefaults = new MailchimpAudienceDefaultsProperties(null, null, null, false);
        MailchimpCredentialsResolver resolver = new MailchimpCredentialsResolver(secretProvider, properties);
        MailchimpHttpClient realClient =
                new MailchimpHttpClient(
                        new MailchimpHttpClientConfig().mailchimpRestClient(properties),
                        properties,
                        resolver,
                        new MailchimpResponseMapper(new MailchimpAudienceMergeFields()),
                        new ProviderErrorTranslator(),
                        new RetryExecutor(),
                        audienceDefaults);

        return useCaseFor(realClient, properties);
    }

    private ExportMailchimpCampaignsUseCase useCaseFor(com.cead.prospect.application.port.MailchimpClient client, MailchimpProperties properties) {
        ExportProperties exportProperties = new ExportProperties(exportRoot.toString(), 5_000);
        ExportPathResolver pathResolver = new ExportPathResolver(exportProperties);
        ExcelExportService exportService =
                new ExcelExportService(pathResolver, new ExportFileNameGenerator(clock), exportProperties);
        Deduplicator deduplicator =
                new Deduplicator(
                        List.of(
                                new EmailDeduplicationStrategy(),
                                new CompanyDeduplicationStrategy(),
                                new DomainDeduplicationStrategy(),
                                new PhoneDeduplicationStrategy()));
        return new ExportMailchimpCampaignsUseCase(
                client,
                exportService,
                deduplicator,
                new MailchimpExportDocumentFactory(clock),
                properties,
                new ExecutionLogger());
    }

    @Test
    void missingIntegrationExportAllReturnsIntegrationNotConfigured() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(
                        realSaasUseCaseWithNoIntegration(), entitlementChecker, usageChecker, audit, clock);

        CurrentMailchimpUser.set(userId.value());
        APIGatewayProxyResponseEvent response;
        try {
            response = handler.handleRequest(eventFor(userId.value(), "{}"), null);
        } finally {
            CurrentMailchimpUser.clear();
        }

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(response.getBody()).contains("INTEGRATION_NOT_CONFIGURED");
    }

    @Test
    void missingIntegrationExportSingleCampaignReturnsIntegrationNotConfigured() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpExportLambdaHandler(
                        realSaasUseCaseWithNoIntegration(), entitlementChecker, usageChecker, audit, clock);

        CurrentMailchimpUser.set(userId.value());
        APIGatewayProxyResponseEvent response;
        try {
            // The regressed path: credential resolution for a single named campaign happens
            // entirely inside ExportMailchimpCampaignsUseCase's own worker thread, never on this
            // (the Lambda's own) thread - before the fix, CurrentMailchimpUser was invisible
            // there and this returned INTERNAL_ERROR instead.
            response = handler.handleRequest(eventFor(userId.value(), "{\"campaignId\":\"c1\"}"), null);
        } finally {
            CurrentMailchimpUser.clear();
        }

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(response.getBody()).contains("INTEGRATION_NOT_CONFIGURED");
    }
}
