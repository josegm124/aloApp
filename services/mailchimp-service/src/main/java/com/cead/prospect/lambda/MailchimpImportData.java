package com.cead.prospect.lambda;

import com.cead.prospect.application.workflow.ImportContactsFromFileResult;

record MailchimpImportData(
        String executionId,
        String status,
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
        long durationMs) {

    static MailchimpImportData from(ImportContactsFromFileResult result) {
        return new MailchimpImportData(
                result.executionId().value(),
                result.status().name(),
                result.audienceId(),
                result.audienceName(),
                result.audienceCreated(),
                result.campaignId(),
                result.campaignName(),
                result.prospectsFound(),
                result.duplicatesRemoved(),
                result.contactsAttempted(),
                result.contactsCreated(),
                result.contactsUpdated(),
                result.contactsSkipped(),
                result.contactsFailed(),
                result.durationMs());
    }
}
