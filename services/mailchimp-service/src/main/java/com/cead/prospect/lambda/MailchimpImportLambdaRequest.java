package com.cead.prospect.lambda;

import com.cead.prospect.application.workflow.ImportContactsFromFileCommand;
import com.cead.prospect.domain.dedup.DeduplicationField;
import java.util.List;

/**
 * Mirrors {@link ImportContactsFromFileCommand} 1:1 - pure structural mapping, no business logic -
 * plus {@code s3Bucket}/{@code s3Key}, an alternative to {@code filePath} for the SaaS cross-Lambda
 * handoff (D5): this Lambda's own {@code /tmp} never sees a file the Lusha export Lambda wrote, so
 * the caller supplies an S3 object reference instead and {@link MailchimpImportLambdaHandler}
 * downloads it before delegating here. Exactly one of the two forms must be given - the handler
 * validates that, not this record.
 */
public record MailchimpImportLambdaRequest(
        String filePath,
        String s3Bucket,
        String s3Key,
        String audienceName,
        String campaignName,
        DeduplicationField deduplicateBy,
        String statusIfNew,
        List<String> tags) {

    /** @param resolvedFilePath the local path to import from - either {@code filePath} as-is, or where the S3 object was downloaded. */
    public ImportContactsFromFileCommand toCommand(String resolvedFilePath) {
        return new ImportContactsFromFileCommand(
                resolvedFilePath, audienceName, campaignName, deduplicateBy, statusIfNew, tags);
    }
}
