package com.cead.prospect.application.mailchimp;

import com.cead.prospect.domain.execution.ExecutionId;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.export.ExportedFile;
import java.util.List;

/**
 * Outcome of a Mailchimp export.
 *
 * <p>One campaign produces exactly one file, so this result is a manifest: {@code files} holds one
 * {@link CampaignFileOutcome} per campaign actually exported. For a single-campaign export, {@code
 * files} has exactly one element — the API layer decides whether to present that as a list or
 * flatten it, per which endpoint was called.
 */
public record MailchimpExportResult(
        ExecutionId executionId,
        ExecutionStatus status,
        int campaignsRequested,
        int campaignsExported,
        int campaignsFailed,
        int recipientRowsExported,
        int duplicatesRemoved,
        long durationMs,
        List<CampaignFileOutcome> files) {

    public MailchimpExportResult {
        files = files == null ? List.of() : List.copyOf(files);
    }

    /** One campaign's exported file, with just enough context to identify it in a manifest. */
    public record CampaignFileOutcome(
            String campaignId, String campaignName, ExportedFile file, int records) {}
}
