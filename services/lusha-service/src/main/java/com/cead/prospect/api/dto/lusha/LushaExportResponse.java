package com.cead.prospect.api.dto.lusha;

import com.cead.prospect.api.dto.common.FileExportResponse;
import com.cead.prospect.domain.execution.ExecutionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Result of a Lusha prospect export, including a full credit accounting.
 *
 * <p>The credit fields are part of the contract, not diagnostics: a caller acting on a user's behalf
 * must be able to report what the operation cost.
 */
@Schema(
        name = "LushaExportResponse",
        description =
                "Outcome of a Lusha export: the file, the counters, and exactly how many credits"
                        + " were charged.")
public record LushaExportResponse(
        @Schema(description = "Correlation id for this run.") String executionId,
        @Schema(description = "Overall outcome.") ExecutionStatus status,
        @Schema(description = "The generated file.") FileExportResponse file,
        @Schema(description = "Contacts the search returned before deduplication.", example = "180")
                int prospectsFound,
        @Schema(description = "Rows written to the file.", example = "147") int prospectsExported,
        @Schema(description = "Rows removed by deduplication.", example = "33")
                int duplicatesRemoved,
        @Schema(
                        description =
                                "Contacts whose details were unlocked. Zero when `reveal` was"
                                        + " empty.",
                        example = "147")
                int prospectsEnriched,
        @Schema(description = "Credits Lusha charged for the search itself.", example = "4")
                int searchCreditsCharged,
        @Schema(description = "Credits Lusha charged for unlocking contact details.", example = "147")
                int revealCreditsCharged,
        @Schema(description = "Total credits charged by this run.", example = "151")
                int totalCreditsCharged,
        @Schema(
                        description =
                                "What the reveal was predicted to cost, from Lusha's own per-contact"
                                        + " pricing, before it ran.",
                        example = "147")
                int estimatedRevealCredits,
        @Schema(description = "Wall-clock duration in milliseconds.") long durationMs,
        @Schema(
                        description =
                                "First 25 prospects, as a sanity check. The complete set is in the"
                                        + " file.")
                List<ProspectDto> sample) {

    /** Rows echoed back in the response. Small on purpose. */
    public static final int SAMPLE_LIMIT = 25;
}
