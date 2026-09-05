package com.cead.prospect.application.lusha;

import com.cead.prospect.domain.execution.ExecutionId;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.export.ExportedFile;
import com.cead.prospect.domain.model.lusha.Prospect;
import java.util.List;

/**
 * Outcome of a Lusha export.
 *
 * <p>{@code creditsCharged} is what Lusha actually billed, as reported in its own responses —
 * reproduced here so a run can be reconciled against the account without guesswork.
 */
public record LushaExportResult(
        ExecutionId executionId,
        ExecutionStatus status,
        ExportedFile file,
        int prospectsFound,
        int prospectsExported,
        int duplicatesRemoved,
        int prospectsEnriched,
        int searchCreditsCharged,
        int revealCreditsCharged,
        int estimatedRevealCredits,
        long durationMs,
        List<Prospect> prospects) {

    public LushaExportResult {
        prospects = prospects == null ? List.of() : List.copyOf(prospects);
    }

    public int totalCreditsCharged() {
        return searchCreditsCharged + revealCreditsCharged;
    }
}
