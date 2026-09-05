package com.cead.prospect.application.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.application.port.ContactsWorkbookReader;
import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.domain.dedup.CompanyDeduplicationStrategy;
import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.dedup.DomainDeduplicationStrategy;
import com.cead.prospect.domain.dedup.EmailDeduplicationStrategy;
import com.cead.prospect.domain.dedup.PhoneDeduplicationStrategy;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.mailchimp.MemberUpsertOutcome;
import com.cead.prospect.exception.ValidationException;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end behaviour of the file-upload workflow, without touching either provider. There is no
 * Lusha call to fake here at all — {@link ContactsWorkbookReader} is stubbed directly with the
 * prospects the "file" is pretended to contain, since the real parsing is already covered by
 * {@code ContactsWorkbookImportReaderTest}'s round trip.
 */
class ImportContactsFromFileUseCaseTest {

    @TempDir Path exportRoot;

    private ImportContactsFromFileUseCase useCaseFor(
            StubMailchimpClient mailchimp, List<Prospect> prospectsInFile) {

        ExportProperties exportProperties = new ExportProperties(exportRoot.toString(), 5_000);
        ExportPathResolver pathResolver = new ExportPathResolver(exportProperties);
        Clock clock = Clock.fixed(Instant.parse("2026-08-19T18:00:00Z"), ZoneOffset.UTC);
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
        Path file = lushaDir.resolve("lusha_prospects_2026-08-19T100000.xlsx");
        Files.write(file, "not a real workbook, the reader is stubbed".getBytes());
        return file.toString();
    }

    private Prospect prospect(String email, String company) {
        return new Prospect(
                "id-" + email, "Jane", "Doe", "Jane Doe", "CISO", List.of(), "VP", null, company,
                company == null ? null : company.toLowerCase() + ".com", "Cybersecurity", "US", "IL",
                "Springfield", null, email, "professional", "high", List.of(), null, null, null,
                List.of(), true, List.of("emails"), 1, null, null);
    }

    private ImportContactsFromFileCommand command(String filePath, DeduplicationField dedupe) {
        return new ImportContactsFromFileCommand(
                filePath, "CISO Prospects", "August outreach", dedupe, "subscribed",
                List.of("lusha-import"));
    }

    @Test
    @DisplayName("creates a new audience and campaign when none exist by that name")
    void createsAudienceAndCampaignWhenMissing() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient();
        String filePath = fakeLushaFile();

        ImportContactsFromFileResult result =
                useCaseFor(mailchimp, List.of(prospect("jane@acme.com", "Acme")))
                        .execute(command(filePath, DeduplicationField.EMAIL));

        assertThat(result.status()).isEqualTo(ExecutionStatus.SUCCESS);
        assertThat(result.audienceCreated()).isTrue();
        assertThat(result.audienceName()).isEqualTo("CISO Prospects");
        assertThat(result.campaignName()).isEqualTo("August outreach");
        assertThat(mailchimp.createdAudiences()).hasSize(1);
        assertThat(mailchimp.createdCampaigns()).hasSize(1);
        assertThat(mailchimp.upsertedMembers()).hasSize(1);
        assertThat(mailchimp.upsertedMembers().get(0).tags()).containsExactly("lusha-import");
    }

    @Test
    @DisplayName("reuses an existing audience by exact name, case-insensitively, without creating one")
    void reusesExistingAudienceByName() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient().withAudience("L1", "ciso prospects", 5);
        String filePath = fakeLushaFile();

        ImportContactsFromFileResult result =
                useCaseFor(mailchimp, List.of(prospect("jane@acme.com", "Acme")))
                        .execute(command(filePath, DeduplicationField.EMAIL));

        assertThat(result.audienceCreated()).isFalse();
        assertThat(result.audienceId()).isEqualTo("L1");
        assertThat(mailchimp.createdAudiences()).isEmpty();
        assertThat(mailchimp.createdCampaigns()).hasSize(1);
    }

    @Test
    @DisplayName("a file path outside the Lusha export directory is refused")
    void rejectsFilePathOutsideExportDirectory() {
        StubMailchimpClient mailchimp = new StubMailchimpClient();

        assertThatThrownBy(
                        () ->
                                useCaseFor(mailchimp, List.of(prospect("jane@acme.com", "Acme")))
                                        .execute(command("/etc/passwd", DeduplicationField.EMAIL)))
                .isInstanceOf(ValidationException.class);

        assertThat(mailchimp.createdAudiences()).isEmpty();
    }

    @Test
    @DisplayName("an empty file is refused before anything is created in Mailchimp")
    void rejectsAnEmptyFile() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient();
        String filePath = fakeLushaFile();

        assertThatThrownBy(
                        () ->
                                useCaseFor(mailchimp, List.of())
                                        .execute(command(filePath, DeduplicationField.EMAIL)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("no prospects");

        assertThat(mailchimp.createdAudiences()).isEmpty();
        assertThat(mailchimp.createdCampaigns()).isEmpty();
    }

    @Test
    @DisplayName("audienceName is required")
    void audienceNameIsRequired() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient();
        String filePath = fakeLushaFile();
        ImportContactsFromFileCommand command =
                new ImportContactsFromFileCommand(
                        filePath, "  ", "August outreach", DeduplicationField.EMAIL, "subscribed",
                        List.of());

        assertThatThrownBy(
                        () ->
                                useCaseFor(mailchimp, List.of(prospect("jane@acme.com", "Acme")))
                                        .execute(command))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("audienceName");
    }

    @Test
    @DisplayName("campaignName is required")
    void campaignNameIsRequired() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient();
        String filePath = fakeLushaFile();
        ImportContactsFromFileCommand command =
                new ImportContactsFromFileCommand(
                        filePath, "CISO Prospects", "  ", DeduplicationField.EMAIL, "subscribed",
                        List.of());

        assertThatThrownBy(
                        () ->
                                useCaseFor(mailchimp, List.of(prospect("jane@acme.com", "Acme")))
                                        .execute(command))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("campaignName");
    }

    @Test
    @DisplayName("an invalid statusIfNew is refused locally")
    void invalidStatusIsRefused() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient();
        String filePath = fakeLushaFile();
        ImportContactsFromFileCommand command =
                new ImportContactsFromFileCommand(
                        filePath, "CISO Prospects", "August outreach", DeduplicationField.EMAIL,
                        "not-a-status", List.of());

        assertThatThrownBy(
                        () ->
                                useCaseFor(mailchimp, List.of(prospect("jane@acme.com", "Acme")))
                                        .execute(command))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("statusIfNew");
    }

    @Test
    @DisplayName("deduplicating by EMAIL removes repeats found in the file")
    void deduplicatesByEmail() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient();
        String filePath = fakeLushaFile();

        ImportContactsFromFileResult result =
                useCaseFor(
                                mailchimp,
                                List.of(
                                        prospect("jane@acme.com", "Acme"),
                                        prospect("jane@acme.com", "Acme"),
                                        prospect("bob@globex.com", "Globex")))
                        .execute(command(filePath, DeduplicationField.EMAIL));

        assertThat(result.prospectsFound()).isEqualTo(3);
        assertThat(result.duplicatesRemoved()).isEqualTo(1);
        assertThat(result.contactsCreated()).isEqualTo(2);
    }

    @Test
    @DisplayName("a prospect with no usable email is skipped, not silently dropped")
    void skipsProspectWithoutEmail() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient();
        String filePath = fakeLushaFile();

        ImportContactsFromFileResult result =
                useCaseFor(mailchimp, List.of(prospect(null, "Acme"), prospect("bob@globex.com", "Globex")))
                        .execute(command(filePath, DeduplicationField.NONE));

        assertThat(result.contactsCreated()).isEqualTo(1);
        assertThat(result.contactsSkipped()).isEqualTo(1);
        assertThat(result.status()).isEqualTo(ExecutionStatus.PARTIAL_SUCCESS);
        assertThat(result.outcomes())
                .filteredOn(o -> o.status() == MemberUpsertOutcome.ImportStatus.SKIPPED_INVALID)
                .hasSize(1);
    }

    @Test
    @DisplayName("the report lands in imports/ and records which audience/campaign received it")
    void writesReportWithAudienceAndCampaignMetadata() throws IOException {
        StubMailchimpClient mailchimp = new StubMailchimpClient();
        String filePath = fakeLushaFile();

        ImportContactsFromFileResult result =
                useCaseFor(mailchimp, List.of(prospect("jane@acme.com", "Acme")))
                        .execute(command(filePath, DeduplicationField.NONE));

        assertThat(result.file().filePath().getParent().getFileName().toString()).isEqualTo("imports");
        assertThat(result.file().fileName())
                .isEqualTo("contacts_from_file_import_2026-08-19T180000.xlsx");
        assertThat(result.campaignId()).isNotBlank();
    }
}
