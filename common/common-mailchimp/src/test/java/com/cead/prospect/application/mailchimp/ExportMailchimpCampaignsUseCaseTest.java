package com.cead.prospect.application.mailchimp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.config.MailchimpProperties;
import com.cead.prospect.domain.dedup.CompanyDeduplicationStrategy;
import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.dedup.DomainDeduplicationStrategy;
import com.cead.prospect.domain.dedup.EmailDeduplicationStrategy;
import com.cead.prospect.domain.dedup.PhoneDeduplicationStrategy;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.execution.Operation;
import com.cead.prospect.domain.model.mailchimp.RecipientActivity;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ExternalApiException;
import com.cead.prospect.exception.ProspectAutomationException;
import com.cead.prospect.exception.ResourceNotFoundException;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.infrastructure.export.ExcelExportService;
import com.cead.prospect.infrastructure.export.ExportFileNameGenerator;
import com.cead.prospect.infrastructure.export.ExportPathResolver;
import com.cead.prospect.infrastructure.logging.ExecutionLogger;
import com.cead.prospect.support.StubMailchimpClient;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Orchestration behaviour of the Mailchimp export.
 *
 * <p>Runs against a stub client and a real Excel writer pointed at a temp directory, so the
 * assertions cover what actually ends up on disk — one file per campaign, with the counters that
 * describe it — rather than just which methods were called.
 */
class ExportMailchimpCampaignsUseCaseTest {

    @TempDir java.nio.file.Path exportRoot;

    private ExportMailchimpCampaignsUseCase useCaseFor(StubMailchimpClient client) {
        return useCaseFor(client, 8);
    }

    private ExportMailchimpCampaignsUseCase useCaseFor(StubMailchimpClient client, int concurrency) {
        ExportProperties exportProperties = new ExportProperties(exportRoot.toString(), 5_000);
        ExportPathResolver pathResolver = new ExportPathResolver(exportProperties);
        Clock clock = Clock.fixed(Instant.parse("2026-08-19T15:15:30Z"), ZoneOffset.UTC);
        ExcelExportService exportService =
                new ExcelExportService(
                        pathResolver, new ExportFileNameGenerator(clock), exportProperties);

        Deduplicator deduplicator =
                new Deduplicator(
                        List.of(
                                new EmailDeduplicationStrategy(),
                                new CompanyDeduplicationStrategy(),
                                new DomainDeduplicationStrategy(),
                                new PhoneDeduplicationStrategy()));

        MailchimpProperties properties =
                new MailchimpProperties(
                        Duration.ofSeconds(1), Duration.ofSeconds(1), 100, 0,
                        Duration.ofMillis(1), 10, true, null, concurrency);

        return new ExportMailchimpCampaignsUseCase(
                client,
                exportService,
                deduplicator,
                new MailchimpExportDocumentFactory(clock),
                properties,
                new ExecutionLogger());
    }

    private RecipientActivity recipient(String email, String campaignId) {
        return new RecipientActivity(
                campaignId, "t", "L1", email, "eid", 1, 1, 0, null,
                OffsetDateTime.parse("2026-08-03T10:00:00Z"),
                OffsetDateTime.parse("2026-08-03T11:00:00Z"),
                OffsetDateTime.parse("2026-08-03T10:30:00Z"),
                OffsetDateTime.parse("2026-08-03T11:00:00Z"),
                List.of("https://example.com"));
    }

    @Test
    @DisplayName("exports every sent campaign, one file per campaign")
    void exportsAllSentCampaigns() {
        StubMailchimpClient client =
                new StubMailchimpClient()
                        .withSentCampaign("c1", "First")
                        .withSentCampaign("c2", "Second");

        MailchimpExportResult result =
                useCaseFor(client)
                        .execute(
                                new MailchimpExportCommand(
                                        null, DeduplicationField.NONE, true, null, null, null, null,
                                        Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT));

        assertThat(result.status()).isEqualTo(ExecutionStatus.SUCCESS);
        assertThat(result.campaignsExported()).isEqualTo(2);
        assertThat(result.files()).hasSize(2);
        result.files().forEach(f -> assertThat(f.file().filePath()).exists());
        assertThat(result.files())
                .extracting(MailchimpExportResult.CampaignFileOutcome::campaignId)
                .containsExactlyInAnyOrder("c1", "c2");
        assertThat(result.files().get(0).file().fileName()).startsWith("mailchimp_campaign_");
    }

    @Test
    @DisplayName("skips drafts: Mailchimp has no report for an unsent campaign")
    void skipsDraftCampaigns() {
        StubMailchimpClient client =
                new StubMailchimpClient()
                        .withSentCampaign("c1", "Sent")
                        .withDraftCampaign("c2", "Draft");

        MailchimpExportResult result =
                useCaseFor(client)
                        .execute(
                                new MailchimpExportCommand(
                                        null, DeduplicationField.NONE, false, null, null, null, null,
                                        Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT));

        assertThat(client.reportCalls).containsExactly("c1");
        assertThat(result.campaignsExported()).isEqualTo(1);
        assertThat(result.files()).hasSize(1);
    }

    @Test
    @DisplayName("one failing campaign yields PARTIAL_SUCCESS and a file for every other campaign")
    void oneFailingCampaignIsPartialSuccess() {
        StubMailchimpClient client =
                new StubMailchimpClient()
                        .withSentCampaign("c1", "First")
                        .withSentCampaign("c2", "Second")
                        .withSentCampaign("c3", "Third");
        client.withFailingReport(
                "c2",
                new ResourceNotFoundException(
                        ErrorCode.CAMPAIGN_NOT_FOUND, "gone", "deleted mid-run"));

        MailchimpExportResult result =
                useCaseFor(client)
                        .execute(
                                new MailchimpExportCommand(
                                        null, DeduplicationField.NONE, false, null, null, null, null,
                                        Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT));

        assertThat(result.status()).isEqualTo(ExecutionStatus.PARTIAL_SUCCESS);
        assertThat(result.campaignsExported()).isEqualTo(2);
        assertThat(result.campaignsFailed()).isEqualTo(1);
        assertThat(result.files()).hasSize(2);
        assertThat(result.files())
                .extracting(MailchimpExportResult.CampaignFileOutcome::campaignId)
                .containsExactlyInAnyOrder("c1", "c3");
        result.files().forEach(f -> assertThat(f.file().filePath()).exists());
    }

    @Test
    @DisplayName("an authentication failure aborts immediately instead of retrying every campaign")
    void authenticationFailureAborts() {
        StubMailchimpClient client =
                new StubMailchimpClient()
                        .withSentCampaign("c1", "First")
                        .withSentCampaign("c2", "Second")
                        .withSentCampaign("c3", "Third");
        client.withFailingReport(
                "c1",
                new ExternalApiException(
                        ErrorCode.AUTHENTICATION_ERROR, "MAILCHIMP", 401, "bad key", "401"));

        // Concurrency pinned to 1: with real parallelism, campaigns already dispatched to other
        // workers are allowed to finish (see the class javadoc), so "only c1 was ever called" is
        // only a guaranteed property when campaigns run one at a time.
        assertThatThrownBy(
                        () ->
                                useCaseFor(client, 1)
                                        .execute(
                                                new MailchimpExportCommand(
                                                        null, DeduplicationField.NONE, false, null,
                                                        null, null, null,
                                                        Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT)))
                .isInstanceOf(ExternalApiException.class);

        // Stopped after the first campaign rather than burning a call per campaign.
        assertThat(client.reportCalls).containsExactly("c1");
    }

    @Test
    @DisplayName("a missing single campaign propagates as CAMPAIGN_NOT_FOUND")
    void singleCampaignNotFoundPropagates() {
        StubMailchimpClient client = new StubMailchimpClient();

        assertThatThrownBy(
                        () ->
                                useCaseFor(client)
                                        .execute(
                                                new MailchimpExportCommand(
                                                        "missing", DeduplicationField.NONE, false,
                                                        null, null, null, null,
                                                        Operation.MAILCHIMP_SINGLE_CAMPAIGN_EXPORT)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("deduplication by EMAIL runs within each campaign's own file")
    void deduplicatesRecipientsByEmailWithinCampaign() {
        StubMailchimpClient client =
                new StubMailchimpClient()
                        .withSentCampaign("c1", "First")
                        .withSentCampaign("c2", "Second");
        // Same address appears in two DIFFERENT campaigns and once TWICE within c1.
        client.withActivity("c1", recipient("jane@acme.com", "c1"), recipient("JANE@acme.com", "c1"));
        client.withActivity("c2", recipient("jane@acme.com", "c2"));

        MailchimpExportResult result =
                useCaseFor(client)
                        .execute(
                                new MailchimpExportCommand(
                                        null, DeduplicationField.EMAIL, true, null, null, null, null,
                                        Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT));

        // Duplicate within c1 collapses; the same address across campaigns is NOT deduplicated.
        assertThat(result.duplicatesRemoved()).isEqualTo(1);
        assertThat(result.recipientRowsExported()).isEqualTo(2); // 1 row in c1's file + 1 in c2's

        var c1File = result.files().stream().filter(f -> f.campaignId().equals("c1")).findFirst().get();
        var c2File = result.files().stream().filter(f -> f.campaignId().equals("c2")).findFirst().get();
        assertThat(c1File.records()).isEqualTo(1);
        assertThat(c2File.records()).isEqualTo(1);
    }

    @Test
    @DisplayName("deduplication by COMPANY leaves one row per company, within the campaign")
    void deduplicatesRecipientsByCompany() {
        StubMailchimpClient client = new StubMailchimpClient().withSentCampaign("c1", "First");
        client.withActivity(
                "c1",
                recipient("jane@acme.com", "c1"),
                recipient("bob@acme.com", "c1"),
                recipient("carl@other.com", "c1"));

        MailchimpExportResult result =
                useCaseFor(client)
                        .execute(
                                new MailchimpExportCommand(
                                        null, DeduplicationField.COMPANY, true, null, null, null,
                                        null, Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT));

        assertThat(result.recipientRowsExported()).isEqualTo(2);
        assertThat(result.duplicatesRemoved()).isEqualTo(1);
    }

    @Test
    @DisplayName("skipping recipient activity avoids the extra call per campaign")
    void skipsActivityWhenNotRequested() {
        StubMailchimpClient client = new StubMailchimpClient().withSentCampaign("c1", "First");

        useCaseFor(client)
                .execute(
                        new MailchimpExportCommand(
                                null, DeduplicationField.NONE, false, null, null, null, null,
                                Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT));

        assertThat(client.activityCalls).isEmpty();
    }

    @Test
    @DisplayName("an inverted date range is rejected before any call is made")
    void rejectsInvertedDateRange() {
        StubMailchimpClient client = new StubMailchimpClient().withSentCampaign("c1", "First");

        assertThatThrownBy(
                        () ->
                                useCaseFor(client)
                                        .execute(
                                                new MailchimpExportCommand(
                                                        null,
                                                        DeduplicationField.NONE,
                                                        false,
                                                        null,
                                                        OffsetDateTime.parse("2026-08-10T00:00:00Z"),
                                                        OffsetDateTime.parse("2026-08-01T00:00:00Z"),
                                                        null,
                                                        Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT)))
                .isInstanceOf(ValidationException.class);

        assertThat(client.reportCalls).isEmpty();
    }

    @Test
    @DisplayName("each file carries the canonical Contacts schema, a Campaign Summary and an audit sheet")
    void writesExpectedSheets() throws IOException {
        StubMailchimpClient client = new StubMailchimpClient().withSentCampaign("c1", "First");
        client.withActivity("c1", recipient("jane@acme.com", "c1"));

        MailchimpExportResult result =
                useCaseFor(client)
                        .execute(
                                new MailchimpExportCommand(
                                        null, DeduplicationField.EMAIL, true, null, null, null, null,
                                        Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT));

        var outcome = result.files().get(0);
        try (Workbook workbook =
                new XSSFWorkbook(Files.newInputStream(outcome.file().filePath()))) {
            assertThat(workbook.getSheet("Contacts")).isNotNull();
            assertThat(workbook.getSheet("Campaign Summary")).isNotNull();

            Sheet execution = workbook.getSheet("Execution");
            assertThat(execution).isNotNull();

            StringBuilder keys = new StringBuilder();
            for (int r = 1; r <= execution.getLastRowNum(); r++) {
                keys.append(execution.getRow(r).getCell(0).getStringCellValue()).append(',');
            }
            assertThat(keys.toString()).contains("executionId").contains("deduplicateBy");

            Sheet contacts = workbook.getSheet("Contacts");
            List<String> headers = new java.util.ArrayList<>();
            contacts.getRow(0).forEach(c -> headers.add(c.getStringCellValue()));
            assertThat(headers)
                    .containsExactly(
                            "Campaign ID", "Campaign Name", "Nombre", "Email", "Teléfono", "Cargo",
                            "Empresa", "Industria", "BD", "Herramienta", "¿Abrió?", "¿Clickeó?",
                            "Open Count", "Click Count", "Fecha apertura", "Fecha click", "Estado",
                            "Last Activity At");
            assertThat(contacts.getRow(1).getCell(0).getStringCellValue()).isEqualTo("c1");
            assertThat(contacts.getRow(1).getCell(3).getStringCellValue()).isEqualTo("jane@acme.com");
            assertThat(contacts.getRow(1).getCell(16).getStringCellValue()).isEqualTo("Nuevo");
        }
    }

    @Test
    @DisplayName("a single-campaign export names the file after that campaign")
    void singleCampaignFileName() {
        StubMailchimpClient client = new StubMailchimpClient().withSentCampaign("abc123", "One");

        MailchimpExportResult result =
                useCaseFor(client)
                        .execute(
                                new MailchimpExportCommand(
                                        "abc123", DeduplicationField.NONE, false, null, null, null,
                                        null, Operation.MAILCHIMP_SINGLE_CAMPAIGN_EXPORT));

        assertThat(result.files()).hasSize(1);
        assertThat(result.files().get(0).file().fileName())
                .isEqualTo("mailchimp_campaign_abc123_one_2026-08-19T151530.xlsx");
    }

    // -------------------------------------------------------------------------------------------
    // Async-boundary exception identity (Stage 3 regression): a per-campaign worker task runs on
    // its own thread (see processCampaignsConcurrently); drain() must unwrap ExecutionException
    // and preserve a known domain exception (ProspectAutomationException, e.g. ExternalApiException
    // above and CAMPAIGN_NOT_FOUND below) rather than genericizing it - but a genuinely unexpected,
    // non-domain failure must still surface as INTERNAL_ERROR, not be reinterpreted as anything
    // more specific. Without this second half, a real bug elsewhere in a worker task would get
    // silently mislabeled instead of surfacing as the unexpected failure it actually is.
    // -------------------------------------------------------------------------------------------
    @Test
    @DisplayName("a genuinely unexpected (non-domain) worker-thread failure surfaces as INTERNAL_ERROR, not a specific domain code")
    void unexpectedNonDomainWorkerFailureBecomesInternalError() {
        StubMailchimpClient client = new StubMailchimpClient().withSentCampaign("c1", "First");
        client.withFailingReport("c1", new IllegalStateException("some invariant this test intentionally breaks"));

        assertThatThrownBy(
                        () ->
                                useCaseFor(client)
                                        .execute(
                                                new MailchimpExportCommand(
                                                        "c1", DeduplicationField.NONE, false, null,
                                                        null, null, null,
                                                        Operation.MAILCHIMP_SINGLE_CAMPAIGN_EXPORT)))
                .isInstanceOf(ProspectAutomationException.class)
                .extracting(e -> ((ProspectAutomationException) e).errorCode())
                .isEqualTo(ErrorCode.INTERNAL_ERROR);
    }
}
