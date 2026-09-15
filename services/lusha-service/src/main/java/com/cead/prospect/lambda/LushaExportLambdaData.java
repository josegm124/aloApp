package com.cead.prospect.lambda;

import com.cead.prospect.application.lusha.LushaExportResult;

/**
 * The caller gets the S3 object reference, never the dataset - same principle {@link
 * com.cead.prospect.domain.export.ExportedFile}'s javadoc states for the local file path, doubly
 * important here since this response can reach an LLM client. Pass {@code bucket}/{@code key} to
 * mailchimp-mcp's {@code import_contacts_from_file} to complete the chained flow; the object is
 * deleted once that import reads it (or after 24h regardless, via the bucket's lifecycle rule).
 */
public record LushaExportLambdaData(
        String bucket,
        String key,
        int recordsFound,
        int recordsExported,
        int duplicatesRemoved,
        int searchCreditsCharged,
        int revealCreditsCharged,
        int totalCreditsCharged) {

    public static LushaExportLambdaData from(LushaExportResult result, String bucket, String key) {
        return new LushaExportLambdaData(
                bucket,
                key,
                result.prospectsFound(),
                result.prospectsExported(),
                result.duplicatesRemoved(),
                result.searchCreditsCharged(),
                result.revealCreditsCharged(),
                result.totalCreditsCharged());
    }
}
