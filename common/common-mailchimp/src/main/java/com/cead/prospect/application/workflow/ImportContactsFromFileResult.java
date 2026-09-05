package com.cead.prospect.application.workflow;

import com.cead.prospect.domain.execution.ExecutionId;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.export.ExportedFile;
import com.cead.prospect.domain.model.mailchimp.MemberUpsertOutcome;
import java.util.List;

/** Outcome of loading a Lusha export file into a (possibly brand-new) Mailchimp audience. */
public record ImportContactsFromFileResult(
        ExecutionId executionId,
        ExecutionStatus status,
        ExportedFile file,
        String audienceId,
        String audienceName,
        boolean audienceCreated,
        String campaignId,
        String campaignName,
        int prospectsFound,
        int duplicatesRemoved,
        int contactsAttempted,
        int contactsCreated,
        int contactsUpdated,
        int contactsSkipped,
        int contactsFailed,
        long durationMs,
        List<MemberUpsertOutcome> outcomes) {

    public ImportContactsFromFileResult {
        outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
    }
}
