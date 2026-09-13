package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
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
import com.cead.prospect.application.port.ContactsWorkbookReader;
import com.cead.prospect.application.workflow.ImportCandidateValidator;
import com.cead.prospect.application.workflow.ImportContactsDocumentFactory;
import com.cead.prospect.application.workflow.ImportContactsFromFileUseCase;
import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.domain.dedup.CompanyDeduplicationStrategy;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.dedup.DomainDeduplicationStrategy;
import com.cead.prospect.domain.dedup.EmailDeduplicationStrategy;
import com.cead.prospect.domain.dedup.PhoneDeduplicationStrategy;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.infrastructure.export.ExcelExportService;
import com.cead.prospect.infrastructure.export.ExportFileNameGenerator;
import com.cead.prospect.infrastructure.export.ExportPathResolver;
import com.cead.prospect.infrastructure.logging.ExecutionLogger;
import com.cead.prospect.support.StubMailchimpClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Mirrors {@link MailchimpExportLambdaHandlerTest}'s approach for the import handler. */
class MailchimpImportLambdaHandlerTest {

    @TempDir Path exportRoot;

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-15T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker =
            new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();

    private ImportContactsFromFileUseCase useCaseFor(StubMailchimpClient mailchimp, List<Prospect> prospectsInFile) {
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
        ContactsWorkbookReader reader = xlsxContent -> prospectsInFile;

        return new ImportContactsFromFileUseCase(
                pathResolver,
                reader,
                deduplicator,
                mailchimp,
                new ImportCandidateValidator(),
                new ImportContactsDocumentFactory(),
                exportService,
                new ExecutionLogger());
    }

    /** A real file must exist under the Lusha export directory for path validation to pass. */
    private String fakeLushaFile() throws IOException {
        Path lushaDir = exportRoot.resolve("lusha");
        Files.createDirectories(lushaDir);
        Path file = lushaDir.resolve("lusha_prospects_2026-09-15T000000.xlsx");
        Files.write(file, "not a real workbook, the reader is stubbed".getBytes());
        return file.toString();
    }

    private Prospect prospect(String email) {
        return new Prospect(
                "id-" + email, "Jane", "Doe", "Jane Doe", "CISO", List.of(), "VP", null, "Acme",
                "acme.com", "Cybersecurity", "US", "IL", "Springfield", null, email, "professional",
                "high", List.of(), null, null, null, List.of(), true, List.of("emails"), 1, null, null);
    }

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withBody(body).withRequestContext(requestContext);
    }

    @Test
    void activeEntitlementAndUnderLimitReturnsSuccessEnvelope() throws IOException {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        String filePath = fakeLushaFile();
        var handler =
                new MailchimpImportLambdaHandler(
                        useCaseFor(new StubMailchimpClient(), List.of(prospect("a@example.com"))),
                        entitlementChecker,
                        usageChecker,
                        audit,
                        clock);

        String body =
                "{\"filePath\":\""
                        + filePath.replace("\\", "\\\\")
                        + "\",\"audienceName\":\"CISO Prospects\",\"campaignName\":\"Sept outreach\"}";
        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), body), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"success\":true").contains("\"audienceCreated\":true");
    }

    @Test
    void missingEntitlementReturns403AndNeverTouchesTheFile() {
        UserId userId = UserId.generate();
        var handler =
                new MailchimpImportLambdaHandler(
                        useCaseFor(new StubMailchimpClient(), List.of()), entitlementChecker, usageChecker, audit, clock);

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        eventFor(userId.value(), "{\"filePath\":\"/nonexistent\",\"audienceName\":\"X\",\"campaignName\":\"Y\"}"),
                        null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
    }

    @Test
    void successfulCallWritesAnAuditRecord() throws IOException {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        String filePath = fakeLushaFile();
        var handler =
                new MailchimpImportLambdaHandler(
                        useCaseFor(new StubMailchimpClient(), List.of(prospect("a@example.com"))),
                        entitlementChecker,
                        usageChecker,
                        audit,
                        clock);

        String body =
                "{\"filePath\":\""
                        + filePath.replace("\\", "\\\\")
                        + "\",\"audienceName\":\"CISO Prospects\",\"campaignName\":\"Sept outreach\"}";
        handler.handleRequest(eventFor(userId.value(), body), null);

        assertThat(audit.records()).hasSize(1);
        var record = audit.records().get(0);
        assertThat(record.userId()).isEqualTo(userId.value());
        assertThat(record.action()).isEqualTo("import");
        assertThat(record.success()).isTrue();
    }

    @Test
    void successfulImportIncrementsUsageExactlyOnce() throws IOException {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        String filePath = fakeLushaFile();
        var handler =
                new MailchimpImportLambdaHandler(
                        useCaseFor(new StubMailchimpClient(), List.of(prospect("a@example.com"))),
                        entitlementChecker,
                        usageChecker,
                        audit,
                        clock);

        String body =
                "{\"filePath\":\""
                        + filePath.replace("\\", "\\\\")
                        + "\",\"audienceName\":\"CISO Prospects\",\"campaignName\":\"Sept outreach\"}";
        handler.handleRequest(eventFor(userId.value(), body), null);

        assertThat(usageCounters.getUsed(userId, "MAILCHIMP", "TEST-PERIOD-1")).isEqualTo(1);
    }

    @Test
    void downstreamFailureReleasesTheReservation_usageEndsAtZero() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        var handler =
                new MailchimpImportLambdaHandler(
                        useCaseFor(new StubMailchimpClient(), List.of()), entitlementChecker, usageChecker, audit, clock);

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        eventFor(userId.value(), "{\"filePath\":\"/nonexistent\",\"audienceName\":\"X\",\"campaignName\":\"Y\"}"),
                        null);

        assertThat(response.getStatusCode()).isNotEqualTo(200);
        assertThat(usageCounters.getUsed(userId, "MAILCHIMP", "TEST-PERIOD-1")).isZero();
    }
}
