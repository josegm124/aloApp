package com.cead.prospect.infrastructure.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * File naming rules.
 *
 * <p>The overwrite tests matter more than they look: this application keeps no database copy of an
 * export, so a name collision that silently replaced yesterday's file would destroy the only copy.
 */
class ExportFileNameGeneratorTest {

    @TempDir Path directory;

    private final ExportFileNameGenerator generator =
            new ExportFileNameGenerator(
                    Clock.fixed(Instant.parse("2026-08-19T15:15:30Z"), ZoneOffset.UTC));

    @Test
    @DisplayName("names encode what the file holds and when it was produced")
    void producesDescriptiveName() {
        Path path = generator.resolveAvailablePath(directory, "mailchimp_all_campaigns", "xlsx");

        assertThat(path.getFileName().toString())
                .isEqualTo("mailchimp_all_campaigns_2026-08-19T151530.xlsx");
    }

    @Test
    @DisplayName("a second export in the same second gets a suffix instead of overwriting")
    void avoidsCollisions() throws IOException {
        Path first = generator.resolveAvailablePath(directory, "lusha_prospects", "xlsx");
        Files.createFile(first);

        Path second = generator.resolveAvailablePath(directory, "lusha_prospects", "xlsx");
        Files.createFile(second);

        Path third = generator.resolveAvailablePath(directory, "lusha_prospects", "xlsx");

        assertThat(second.getFileName().toString())
                .isEqualTo("lusha_prospects_2026-08-19T151530_2.xlsx");
        assertThat(third.getFileName().toString())
                .isEqualTo("lusha_prospects_2026-08-19T151530_3.xlsx");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("a campaign id containing path separators cannot escape the directory")
    void sanitisesTraversalAttempts() {
        Path path =
                generator.resolveAvailablePath(directory, "mailchimp_campaign_../../etc/passwd", "xlsx");

        assertThat(path.getParent()).isEqualTo(directory);
        assertThat(path.getFileName().toString()).doesNotContain("..").doesNotContain("/");
    }

    @Test
    @DisplayName("awkward characters are replaced rather than rejected")
    void sanitisesUnusualCharacters() {
        Path path = generator.resolveAvailablePath(directory, "Campaign #7: Q3 (final)", "xlsx");

        assertThat(path.getFileName().toString())
                .matches("[a-z0-9._-]+T[0-9]+\\.xlsx")   // only the timestamp keeps an uppercase T
                .startsWith("campaign_7_q3_final");
    }

    @Test
    @DisplayName("a very long base name is truncated to stay filesystem-safe")
    void truncatesLongNames() {
        Path path = generator.resolveAvailablePath(directory, "x".repeat(400), "xlsx");

        assertThat(path.getFileName().toString().length()).isLessThan(200);
    }
}
