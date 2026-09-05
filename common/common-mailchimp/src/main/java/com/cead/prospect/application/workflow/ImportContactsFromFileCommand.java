package com.cead.prospect.application.workflow;

import com.cead.prospect.domain.dedup.DeduplicationField;
import java.util.List;

/**
 * Input to the file-upload workflow: load a Lusha export file already on disk into a Mailchimp
 * audience, rather than searching Lusha directly.
 *
 * @param filePath absolute path to a {@code .xlsx} file previously written by
 *     {@code POST /api/v1/lusha/prospects/export}, under this application's configured Lusha export
 *     directory
 * @param audienceName the destination Mailchimp audience. An exact (case-insensitive) match is
 *     reused if one exists; otherwise a new audience is created with this name.
 * @param campaignName title of the empty draft campaign created for this audience
 * @param statusIfNew subscription status applied to contacts Mailchimp has not seen before. Existing
 *     contacts always keep the status they already have.
 * @param tags Mailchimp tags applied to every imported contact
 */
public record ImportContactsFromFileCommand(
        String filePath,
        String audienceName,
        String campaignName,
        DeduplicationField deduplicateBy,
        String statusIfNew,
        List<String> tags) {

    public ImportContactsFromFileCommand {
        deduplicateBy = deduplicateBy == null ? DeduplicationField.EMAIL : deduplicateBy;
        statusIfNew = (statusIfNew == null || statusIfNew.isBlank()) ? "subscribed" : statusIfNew;
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
