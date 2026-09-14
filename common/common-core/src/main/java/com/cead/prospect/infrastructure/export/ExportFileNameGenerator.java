package com.cead.prospect.infrastructure.export;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Builds descriptive, collision-free file names.
 *
 * <p>Two properties matter and are tested:
 *
 * <ul>
 *   <li><b>Descriptive.</b> The name says what the file holds without opening it, e.g.
 *       {@code mailchimp_campaign_abc123_2026-08-19T091645.xlsx}.
 *   <li><b>Never overwrites.</b> Two exports in the same second get {@code …_2}, {@code …_3}. An
 *       export that silently replaced an earlier one would destroy data this application has no
 *       database copy of.
 * </ul>
 *
 * <p>The clock is injected so the timestamp is deterministic in tests.
 */
@Component
public class ExportFileNameGenerator {

    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmmss", Locale.ROOT);

    private static final int MAX_COLLISION_ATTEMPTS = 1_000;

    private final Clock clock;

    /**
     * Explicitly this module's own {@code clock} (JVM-default-zone), never common-platform's
     * {@code platformClock} (UTC): file names should read in whoever's running this tool's own
     * local time, not UTC. In a context where both beans are present (a product *LambdaContext
     * that also loads common-platform's AWS/entitlement/usage beans), this already resolved to the
     * right bean via Spring's by-name tiebreak on the matching {@code clock} parameter name - this
     * qualifier makes that explicit instead of relying on the parameter happening to be named
     * identically to the bean.
     */
    public ExportFileNameGenerator(@Qualifier("clock") Clock clock) {
        this.clock = clock;
    }

    /**
     * Returns a path in {@code directory} that does not yet exist.
     *
     * @param baseName descriptive prefix, e.g. {@code mailchimp_all_campaigns}
     * @param extension without the dot, e.g. {@code xlsx}
     */
    public Path resolveAvailablePath(Path directory, String baseName, String extension) {
        String stamp = LocalDateTime.now(clock).format(TIMESTAMP);
        String safeBase = sanitize(baseName);

        Path candidate = directory.resolve("%s_%s.%s".formatted(safeBase, stamp, extension));
        int suffix = 2;
        while (Files.exists(candidate) && suffix <= MAX_COLLISION_ATTEMPTS) {
            candidate = directory.resolve("%s_%s_%d.%s".formatted(safeBase, stamp, suffix, extension));
            suffix++;
        }
        return candidate;
    }

    /**
     * Keeps names portable and prevents a provider-supplied id from escaping the directory: a
     * campaign id containing {@code ../} would otherwise redirect the write.
     */
    private String sanitize(String raw) {
        String cleaned = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "_");
        // Collapse dot runs too: separators are already gone, but leaving ".." in a name is both
        // confusing and, on some tools, a traversal hazard.
        cleaned = cleaned.replaceAll("\\.{2,}", ".");
        cleaned = cleaned.replaceAll("_{2,}", "_").replaceAll("^[._]+|[._]+$", "");
        if (cleaned.isEmpty()) {
            cleaned = "export";
        }
        return cleaned.length() > 120 ? cleaned.substring(0, 120) : cleaned;
    }
}
