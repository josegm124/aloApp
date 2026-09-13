package com.cead.prospect.application.lusha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.config.LushaProperties;
import com.cead.prospect.domain.dedup.CompanyDeduplicationStrategy;
import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.dedup.DomainDeduplicationStrategy;
import com.cead.prospect.domain.dedup.EmailDeduplicationStrategy;
import com.cead.prospect.domain.dedup.PhoneDeduplicationStrategy;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.exception.CreditRiskException;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.infrastructure.export.ExcelExportService;
import com.cead.prospect.infrastructure.export.ExportFileNameGenerator;
import com.cead.prospect.infrastructure.export.ExportPathResolver;
import com.cead.prospect.infrastructure.logging.ExecutionLogger;
import com.cead.prospect.support.StubLushaClient;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Credit-control behaviour of the Lusha export.
 *
 * <p>Most of these tests assert on what was <em>not</em> called. That is the point: the value of
 * this use case is in the calls it declines to make.
 */
class ExportLushaProspectsUseCaseTest {

    @TempDir Path exportRoot;

    private ExportLushaProspectsUseCase useCaseFor(StubLushaClient client) {
        ExportProperties exportProperties = new ExportProperties(exportRoot.toString(), 5_000);
        Clock clock = Clock.fixed(Instant.parse("2026-08-19T16:20:05Z"), ZoneOffset.UTC);
        ExcelExportService exportService =
                new ExcelExportService(
                        new ExportPathResolver(exportProperties),
                        new ExportFileNameGenerator(clock),
                        exportProperties);

        LushaProperties properties =
                new LushaProperties(
                        null, Duration.ofSeconds(1), Duration.ofSeconds(1),
                        50, 10, 1000, 100, 0, Duration.ofMillis(1), null);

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

        return new ExportLushaProspectsUseCase(
                fetcher, exportService, new LushaExportDocumentFactory(), executionLogger);
    }

    private ProspectSearchCriteria criteria() {
        return new ProspectSearchCriteria(
                List.of("CTO"), null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    @DisplayName("an empty filter set is refused without any call to Lusha")
    void emptyCriteriaIsRefused() {
        StubLushaClient client = new StubLushaClient().withPreview("1", "Acme", 1, "emails");

        assertThatThrownBy(
                        () ->
                                useCaseFor(client)
                                        .execute(
                                                new LushaExportCommand(
                                                        new ProspectSearchCriteria(
                                                                null, null, null, null, null, null,
                                                                null, null, null, null, null),
                                                        List.of(RevealField.EMAILS),
                                                        DeduplicationField.NONE,
                                                        null,
                                                        null)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("At least one search filter is required");

        assertThat(client.enrichCalls).isEmpty();
    }

    @Test
    @DisplayName("search-only mode never enriches and spends no reveal credits")
    void searchOnlyDoesNotEnrich() {
        StubLushaClient client =
                new StubLushaClient()
                        .withSearchCredits(3)
                        .withPreview("1", "Acme", 2, "emails")
                        .withPreview("2", "Globex", 2, "emails");

        LushaExportResult result =
                useCaseFor(client)
                        .execute(
                                new LushaExportCommand(
                                        criteria(), List.of(), DeduplicationField.NONE, null, null));

        assertThat(client.enrichCalls).isEmpty();
        assertThat(result.prospectsEnriched()).isZero();
        assertThat(result.revealCreditsCharged()).isZero();
        assertThat(result.searchCreditsCharged()).isEqualTo(3);
        assertThat(result.prospectsExported()).isEqualTo(2);
        assertThat(result.file().filePath()).exists();
    }

    @Test
    @DisplayName("deduplication runs BEFORE enrichment, so only survivors are paid for")
    void deduplicatesBeforeEnriching() {
        StubLushaClient client =
                new StubLushaClient()
                        .withPreview("1", "Acme", 1, "emails")
                        .withPreview("2", "Acme", 1, "emails")
                        .withPreview("3", "Acme", 1, "emails")
                        .withPreview("4", "Globex", 1, "emails");

        LushaExportResult result =
                useCaseFor(client)
                        .execute(
                                new LushaExportCommand(
                                        criteria(),
                                        List.of(RevealField.EMAILS),
                                        DeduplicationField.COMPANY,
                                        null,
                                        null));

        // Four found, two companies: only two contacts were ever submitted for reveal.
        assertThat(result.prospectsFound()).isEqualTo(4);
        assertThat(result.duplicatesRemoved()).isEqualTo(2);
        assertThat(client.totalContactsEnriched()).isEqualTo(2);
        assertThat(result.prospectsExported()).isEqualTo(2);
    }

    @Test
    @DisplayName("the estimate is refused against the budget before anything is revealed")
    void creditBudgetStopsTheRunBeforeRevealing() {
        StubLushaClient client =
                new StubLushaClient()
                        .withPreview("1", "Acme", 10, "emails")
                        .withPreview("2", "Globex", 10, "emails");

        assertThatThrownBy(
                        () ->
                                useCaseFor(client)
                                        .execute(
                                                new LushaExportCommand(
                                                        criteria(),
                                                        List.of(RevealField.EMAILS),
                                                        DeduplicationField.NONE,
                                                        null,
                                                        5)))
                .isInstanceOf(CreditRiskException.class)
                .hasMessageContaining("20 Lusha credits")
                .hasMessageContaining("no reveal credits were spent");

        assertThat(client.enrichCalls).isEmpty();
    }

    @Test
    @DisplayName("a budget that covers the estimate lets the reveal proceed")
    void withinBudgetProceeds() {
        StubLushaClient client =
                new StubLushaClient()
                        .withEnrichCredits(2)
                        .withPreview("1", "Acme", 1, "emails")
                        .withPreview("2", "Globex", 1, "emails");

        LushaExportResult result =
                useCaseFor(client)
                        .execute(
                                new LushaExportCommand(
                                        criteria(),
                                        List.of(RevealField.EMAILS),
                                        DeduplicationField.NONE,
                                        null,
                                        10));

        assertThat(result.estimatedRevealCredits()).isEqualTo(2);
        assertThat(result.revealCreditsCharged()).isEqualTo(2);
        assertThat(result.prospectsEnriched()).isEqualTo(2);
        assertThat(result.prospects().get(0).email()).isEqualTo("user1@example.com");
    }

    @Test
    @DisplayName("contacts that hold none of the requested fields are not submitted for reveal")
    void skipsContactsWithoutTheRequestedData() {
        StubLushaClient client =
                new StubLushaClient()
                        .withPreview("1", "Acme", 1, "emails")
                        .withPreview("2", "Globex", 1, "phones");

        useCaseFor(client)
                .execute(
                        new LushaExportCommand(
                                criteria(),
                                List.of(RevealField.EMAILS),
                                DeduplicationField.NONE,
                                null,
                                null));

        // Only the contact Lusha says has an email was sent.
        assertThat(client.enrichCalls).hasSize(1);
        assertThat(client.enrichCalls.get(0)).containsExactly("1");
    }

    @Test
    @DisplayName("maxResults caps what the search returns and therefore what it costs")
    void maxResultsCapsTheSearch() {
        StubLushaClient client = new StubLushaClient();
        for (int i = 1; i <= 40; i++) {
            client.withPreview(String.valueOf(i), "Company" + i, 1, "emails");
        }

        LushaExportResult result =
                useCaseFor(client)
                        .execute(
                                new LushaExportCommand(
                                        criteria(), List.of(), DeduplicationField.NONE, 12, null));

        assertThat(result.prospectsFound()).isEqualTo(12);
        assertThat(result.prospectsExported()).isEqualTo(12);
    }

    @Test
    @DisplayName("maxResults above the configured ceiling is refused")
    void maxResultsAboveCeilingIsRefused() {
        StubLushaClient client = new StubLushaClient().withPreview("1", "Acme", 1, "emails");

        assertThatThrownBy(
                        () ->
                                useCaseFor(client)
                                        .execute(
                                                new LushaExportCommand(
                                                        criteria(), List.of(),
                                                        DeduplicationField.NONE, 999_999, null)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("ceiling");
    }

    @Test
    @DisplayName("the file is named for Lusha and lands in the lusha/ subdirectory")
    void writesToLushaSubdirectory() {
        StubLushaClient client = new StubLushaClient().withPreview("1", "Acme", 1, "emails");

        LushaExportResult result =
                useCaseFor(client)
                        .execute(
                                new LushaExportCommand(
                                        criteria(), List.of(), DeduplicationField.NONE, null, null));

        assertThat(result.file().fileName()).isEqualTo("lusha_prospects_2026-08-19T162005.xlsx");
        assertThat(result.file().filePath().getParent().getFileName().toString()).isEqualTo("lusha");
    }
}
