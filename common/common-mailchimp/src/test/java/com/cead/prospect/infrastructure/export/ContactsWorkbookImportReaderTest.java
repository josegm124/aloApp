package com.cead.prospect.infrastructure.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.application.lusha.LushaExportCommand;
import com.cead.prospect.application.lusha.LushaExportDocumentFactory;
import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.execution.Operation;
import com.cead.prospect.domain.export.ExportDocument;
import com.cead.prospect.domain.export.ExportedFile;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.exception.ValidationException;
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
 * Round-trips a real Lusha export workbook: whatever {@link ExcelExportService} +
 * {@link LushaExportDocumentFactory} write is exactly what this class must read back, since this is
 * the only way the file-upload workflow is exercised without a live Lusha or Mailchimp account.
 */
class ContactsWorkbookImportReaderTest {

    @TempDir Path exportRoot;

    private final ContactsWorkbookImportReader reader = new ContactsWorkbookImportReader();
    private final LushaExportDocumentFactory documentFactory = new LushaExportDocumentFactory();

    private ExcelExportService exportService() {
        ExportProperties properties = new ExportProperties(exportRoot.toString(), 5_000);
        return new ExcelExportService(
                new ExportPathResolver(properties),
                new ExportFileNameGenerator(
                        Clock.fixed(Instant.parse("2026-08-19T10:00:00Z"), ZoneOffset.UTC)),
                properties);
    }

    private Prospect fullProspect() {
        return new Prospect(
                "lusha-1",
                "Jane",
                "Doe",
                "Jane Doe",
                "CISO",
                List.of("Security", "IT"),
                "VP",
                "co-1",
                "Acme Inc",
                "acme.com",
                "Cybersecurity",
                "US",
                "IL",
                "Springfield",
                "https://linkedin.com/in/janedoe",
                "jane@acme.com",
                "professional",
                "high",
                List.of("jane.doe@acme.com"),
                "+1 555-0100",
                "mobile",
                false,
                List.of("+1 555-0101"),
                true,
                List.of("emails", "phones"),
                4,
                null,
                null);
    }

    private byte[] writeAndReadBytes(List<Prospect> prospects) throws IOException {
        ExecutionContext context = ExecutionContext.start(Operation.LUSHA_PROSPECT_EXPORT);
        LushaExportCommand command =
                new LushaExportCommand(
                        new ProspectSearchCriteria(
                                List.of("CISO"), null, null, null, null, null, null, null, null, null,
                                null),
                        List.of(RevealField.EMAILS, RevealField.PHONES),
                        DeduplicationField.NONE,
                        100,
                        50);
        ExportDocument document = documentFactory.build(context, command, prospects, 0, 0, 4, 8, 8);
        ExportedFile file = exportService().export(document);
        return Files.readAllBytes(file.filePath());
    }

    @Test
    @DisplayName("reads back every field written by a real export, unchanged")
    void roundTripsAFullProspect() throws IOException {
        Prospect original = fullProspect();

        List<Prospect> read = reader.read(writeAndReadBytes(List.of(original)));

        assertThat(read).hasSize(1);
        Prospect back = read.get(0);
        assertThat(back.firstName()).isEqualTo("Jane");
        assertThat(back.lastName()).isEqualTo("Doe");
        assertThat(back.jobTitle()).isEqualTo("CISO");
        assertThat(back.departments()).containsExactly("Security", "IT");
        assertThat(back.companyName()).isEqualTo("Acme Inc");
        assertThat(back.companyDomain()).isEqualTo("acme.com");
        assertThat(back.country()).isEqualTo("US");
        assertThat(back.email()).isEqualTo("jane@acme.com");
        assertThat(back.additionalEmails()).containsExactly("jane.doe@acme.com");
        assertThat(back.phone()).isEqualTo("+1 555-0100");
        assertThat(back.doNotCall()).isFalse();
        assertThat(back.additionalPhones()).containsExactly("+1 555-0101");
        assertThat(back.revealed()).isTrue();
        assertThat(back.availableDataPoints()).containsExactly("emails", "phones");
        assertThat(back.estimatedRevealCredits()).isEqualTo(4);
        // companyId is not a written column, so it is not expected to survive the round trip.
        assertThat(back.companyId()).isNull();
    }

    @Test
    @DisplayName("a prospect with only the required fields round-trips without error")
    void roundTripsAMinimalProspect() throws IOException {
        Prospect minimal =
                new Prospect(
                        null, null, null, null, null, List.of(), null, null, null, null, null, null,
                        null, null, null, "jane@acme.com", null, null, List.of(), null, null, null,
                        List.of(), false, List.of(), 0, null, null);

        List<Prospect> read = reader.read(writeAndReadBytes(List.of(minimal)));

        assertThat(read).hasSize(1);
        assertThat(read.get(0).email()).isEqualTo("jane@acme.com");
        assertThat(read.get(0).firstName()).isNull();
        assertThat(read.get(0).departments()).isEmpty();
    }

    @Test
    @DisplayName("an empty prospect list round-trips to an empty list, not an error")
    void roundTripsAnEmptyExport() throws IOException {
        assertThat(reader.read(writeAndReadBytes(List.of()))).isEmpty();
    }

    @Test
    @DisplayName("a workbook with no 'Prospects' sheet is rejected with a caller-fixable error")
    void rejectsAWorkbookWithoutTheExpectedSheet() throws IOException {
        ExportDocument document =
                ExportDocument.builder("not-lusha", com.cead.prospect.domain.export.ExportSubdirectory.MAILCHIMP)
                        .sheet(
                                "Campaigns",
                                List.of(
                                        com.cead.prospect.domain.export.ExportColumn.of(
                                                "Name", (String s) -> s)),
                                List.of("x"))
                        .build();
        byte[] bytes = Files.readAllBytes(exportService().export(document).filePath());

        assertThatThrownBy(() -> reader.read(bytes))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Prospects");
    }

    @Test
    @DisplayName("a file that is not a real workbook is rejected, not thrown as an internal error")
    void rejectsGarbageBytes() {
        byte[] garbage = "this is not an xlsx file".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertThatThrownBy(() -> reader.read(garbage)).isInstanceOf(ValidationException.class);
    }
}
