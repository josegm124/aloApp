package com.cead.prospect.infrastructure.mailchimp;

import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Maps each Mailchimp audience (list) to its real {@code MMERGEn} tags for job title and industry.
 *
 * <p>Mailchimp assigns {@code MMERGEn} numbers to custom merge fields independently per audience —
 * the same number can mean a completely different field in two different lists, or not exist at
 * all. There is no way to discover "the job title field" generically; each audience's fields were
 * inspected via {@code GET /lists/{list_id}/merge-fields} and hand-verified against their visible
 * names in the Mailchimp UI on 2026-08-20.
 *
 * <p>An audience not listed here (a new one created later, for instance) simply gets no mapping —
 * {@link #cargoTag} and {@link #industriaTag} return {@code null}, and the corresponding columns
 * stay blank. That is the safe default: guessing a tag for an unverified audience is exactly the
 * mistake this class exists to prevent.
 */
@Component
public class MailchimpAudienceMergeFields {

    private record Tags(String cargoTag, String industriaTag) {}

    private static final Map<String, Tags> BY_LIST_ID =
            Map.of(
                    "7f69cb5403", new Tags("MMERGE8", "MMERGE5"), // BD 1: Job Title / Industry Category
                    "22ef76ac43", new Tags("MMERGE8", "MMERGE5"), // BD 2: Puesto / Giro
                    "fd9113f33c", new Tags("MMERGE6", "MMERGE7"), // BD 3: Puesto / Giro
                    "0baee1c0e1", new Tags("MMERGE8", "MMERGE5"), // BD 4 Smart Wolke: Puesto / Giro
                    "c9d3e09ddb", new Tags("MMERGE9", "MMERGE7") // BD 5: Puesto / Giro
                    );

    /** The merge tag holding job title for this audience, or {@code null} if unverified. */
    public String cargoTag(String listId) {
        Tags tags = BY_LIST_ID.get(listId);
        return tags == null ? null : tags.cargoTag();
    }

    /** The merge tag holding industry for this audience, or {@code null} if unverified. */
    public String industriaTag(String listId) {
        Tags tags = BY_LIST_ID.get(listId);
        return tags == null ? null : tags.industriaTag();
    }
}
