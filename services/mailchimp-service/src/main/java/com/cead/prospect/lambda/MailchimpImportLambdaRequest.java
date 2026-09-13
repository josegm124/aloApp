package com.cead.prospect.lambda;

import com.cead.prospect.application.workflow.ImportContactsFromFileCommand;
import com.cead.prospect.domain.dedup.DeduplicationField;
import java.util.List;

/** Mirrors {@link ImportContactsFromFileCommand} 1:1 - pure structural mapping, no business logic. */
public record MailchimpImportLambdaRequest(
        String filePath,
        String audienceName,
        String campaignName,
        DeduplicationField deduplicateBy,
        String statusIfNew,
        List<String> tags) {

    public ImportContactsFromFileCommand toCommand() {
        return new ImportContactsFromFileCommand(filePath, audienceName, campaignName, deduplicateBy, statusIfNew, tags);
    }
}
