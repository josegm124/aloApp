package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.infrastructure.handoff.EphemeralS3Handoff;
import com.cead.platform.support.FixedUsageLimitProvider;
import com.cead.platform.support.FixedUsagePeriodProvider;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryUsageCounterRepository;
import com.cead.prospect.application.lusha.ExportLushaProspectsUseCase;
import com.cead.prospect.application.lusha.LushaExportDocumentFactory;
import com.cead.prospect.application.lusha.LushaProspectFetcher;
import com.cead.prospect.application.lusha.LushaRequestValidator;
import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.config.LushaProperties;
import com.cead.prospect.domain.dedup.CompanyDeduplicationStrategy;
import com.cead.prospect.domain.dedup.DomainDeduplicationStrategy;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.dedup.EmailDeduplicationStrategy;
import com.cead.prospect.domain.dedup.PhoneDeduplicationStrategy;
import com.cead.prospect.infrastructure.export.ExcelExportService;
import com.cead.prospect.infrastructure.export.ExportFileNameGenerator;
import com.cead.prospect.infrastructure.export.ExportPathResolver;
import com.cead.prospect.infrastructure.logging.ExecutionLogger;
import com.cead.prospect.support.StubLushaClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** D5: {@code POST /lusha/export}, the SaaS half of the chained Lusha->Mailchimp flow. */
class LushaExportLambdaHandlerTest {

    @TempDir Path exportRoot;

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-15T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryUsageCounterRepository usageCounters = new InMemoryUsageCounterRepository();
    private final UsageChecker usageChecker =
            new UsageChecker(usageCounters, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();

    private ExportLushaProspectsUseCase useCaseFor(StubLushaClient client) {
        ExportProperties exportProperties = new ExportProperties(exportRoot.toString(), 5_000);
        ExcelExportService exportService =
                new ExcelExportService(new ExportPathResolver(exportProperties), new ExportFileNameGenerator(clock), exportProperties);
        LushaProperties properties =
                new LushaProperties(null, Duration.ofSeconds(1), Duration.ofSeconds(1), 50, 10, 1000, 100, 0, Duration.ofMillis(1), null);
        ExecutionLogger executionLogger = new ExecutionLogger();
        LushaProspectFetcher fetcher =
                new LushaProspectFetcher(
                        client,
                        new Deduplicator(
                                List.of(
                                        new EmailDeduplicationStrategy(),
                                        new CompanyDeduplicationStrategy(),
                                        new DomainDeduplicationStrategy(),
                                        new PhoneDeduplicationStrategy())),
                        new LushaRequestValidator(properties),
                        properties,
                        executionLogger);
        return new ExportLushaProspectsUseCase(fetcher, exportService, new LushaExportDocumentFactory(), executionLogger);
    }

    /** Records every upload/delete instead of touching S3, and lets tests assert on the exact local file handed to it. */
    private static final class RecordingHandoff extends EphemeralS3Handoff {
        final List<Path> uploaded = new ArrayList<>();
        final List<Path> deletedLocalCopies = new ArrayList<>();
        boolean uploadedFileStillExistsAtUploadTime;

        RecordingHandoff() {
            super(null);
        }

        @Override
        public String upload(String keyPrefix, Path localFile) {
            uploaded.add(localFile);
            uploadedFileStillExistsAtUploadTime = Files.exists(localFile);
            return keyPrefix + "/fixed-key.xlsx";
        }

        @Override
        public String bucketName() {
            return "aloapp-handoff-test";
        }
    }

    private APIGatewayProxyRequestEvent eventFor(String userId, String body) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withBody(body);
    }

    private static final String VALID_BODY = "{\"jobTitles\":[\"CTO\"],\"maxResults\":5}";

    @Test
    void missingEntitlementReturns403() {
        UserId userId = UserId.generate();
        var handler =
                new LushaExportLambdaHandler(
                        useCaseFor(new StubLushaClient()), entitlementChecker, usageChecker, audit, new RecordingHandoff(), clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
        assertThat(response.getBody()).contains("ENTITLEMENT_DENIED");
    }

    @Test
    void successfulExportUploadsToS3DeletesTheLocalCopyAndReturnsTheObjectReferenceNeverTheDataset() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        StubLushaClient client = new StubLushaClient().withPreview("c1", "Acme", 0, "emails").withSearchCredits(2);
        RecordingHandoff handoff = new RecordingHandoff();
        var handler = new LushaExportLambdaHandler(useCaseFor(client), entitlementChecker, usageChecker, audit, handoff, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), VALID_BODY), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"success\":true")
                .contains("\"bucket\":\"aloapp-handoff-test\"")
                .contains("\"key\":\"lusha-exports/fixed-key.xlsx\"")
                .doesNotContain("\"contacts\"") // never the dataset, only the object reference
                .doesNotContain("\"email\"");
        assertThat(handoff.uploaded).hasSize(1);
        assertThat(handoff.uploadedFileStillExistsAtUploadTime).as("file must exist at upload time, before cleanup").isTrue();
        assertThat(handoff.uploaded.get(0)).doesNotExist(); // deleted after upload - ephemeral, never a store
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isEqualTo(1);
    }

    @Test
    void anEmptyFilterIsAValidationErrorReleasesTheReservationAndNeverTouchesS3() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        RecordingHandoff handoff = new RecordingHandoff();
        var handler =
                new LushaExportLambdaHandler(useCaseFor(new StubLushaClient()), entitlementChecker, usageChecker, audit, handoff, clock);

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "{}"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("VALIDATION_ERROR");
        assertThat(usageCounters.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isZero();
        assertThat(handoff.uploaded).isEmpty();
    }
}
