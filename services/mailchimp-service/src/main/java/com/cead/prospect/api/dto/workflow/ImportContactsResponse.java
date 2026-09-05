package com.cead.prospect.api.dto.workflow;

import com.cead.prospect.api.dto.common.FileExportResponse;
import com.cead.prospect.domain.execution.ExecutionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Outcome of importing a contacts file into a Mailchimp audience and a new draft campaign. */
@Schema(
        name = "ImportContactsResponse",
        description =
                "Outcome of importing a contacts file into Mailchimp: the audience and campaign"
                        + " used, per-contact results, and the report file.")
public record ImportContactsResponse(
        @Schema(description = "Correlation id for this run.") String executionId,
        @Schema(
                        description =
                                "SUCCESS when every contact was imported; PARTIAL_SUCCESS when some"
                                        + " were skipped or rejected; FAILED when none were"
                                        + " imported.")
                ExecutionStatus status,
        @Schema(description = "The report file, containing outcomes and prospect data.")
                FileExportResponse file,
        @Schema(description = "Destination audience id.") String audienceId,
        @Schema(description = "Destination audience name.") String audienceName,
        @Schema(
                        description =
                                "True if no audience with this name existed yet and a new one was"
                                        + " created; false if an existing audience was reused.")
                boolean audienceCreated,
        @Schema(description = "Id of the empty draft campaign created for this run.")
                String campaignId,
        @Schema(description = "Title of the draft campaign created for this run.")
                String campaignName,
        @Schema(description = "Prospects found in the file, before deduplication.", example = "180")
                int prospectsFound,
        @Schema(description = "Prospects removed by deduplication.", example = "33")
                int duplicatesRemoved,
        @Schema(description = "Contacts sent to or evaluated for Mailchimp.", example = "147")
                int contactsAttempted,
        @Schema(description = "Contacts newly added to the audience.", example = "120")
                int contactsCreated,
        @Schema(
                        description =
                                "Contacts that already existed and had their details refreshed. No"
                                        + " duplicates are created.",
                        example = "22")
                int contactsUpdated,
        @Schema(
                        description =
                                "Contacts not sent because they had no usable email. See the file"
                                        + " for the reason per contact.",
                        example = "4")
                int contactsSkipped,
        @Schema(description = "Contacts Mailchimp rejected.", example = "1") int contactsFailed,
        @Schema(description = "Wall-clock duration in milliseconds.") long durationMs,
        @Schema(
                        description =
                                "First 25 per-contact outcomes, as a sanity check. All of them are"
                                        + " in the file.")
                List<ContactImportOutcome> sample) {

    /** Rows echoed back in the response. */
    public static final int SAMPLE_LIMIT = 25;

    @Schema(name = "ContactImportOutcome", description = "What happened to one contact.")
    public record ContactImportOutcome(
            @Schema(description = "Contact email address.") String email,
            @Schema(
                            description = "Result for this contact.",
                            allowableValues = {"CREATED", "UPDATED", "SKIPPED_INVALID", "FAILED"})
                    String result,
            @Schema(description = "Why, when the contact was skipped or rejected.") String detail) {}
}
