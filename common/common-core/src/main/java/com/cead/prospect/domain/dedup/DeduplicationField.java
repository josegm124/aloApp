package com.cead.prospect.domain.dedup;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The column a caller wants duplicates collapsed on.
 *
 * <p>This enum is the public, LLM-facing vocabulary. Adding a value here plus one
 * {@link DeduplicationStrategy} implementation is the whole cost of supporting a new key: no export
 * code, no use case and no controller changes.
 */
@Schema(
        name = "DeduplicationField",
        description =
                "Which column duplicates are collapsed on. NONE exports every record, including"
                        + " duplicates. Records that have no value for the chosen field are always"
                        + " kept, never discarded.")
public enum DeduplicationField {

    @Schema(description = "Export everything; do not remove duplicates.")
    NONE,

    @Schema(description = "Collapse records sharing the same email address (case-insensitive).")
    EMAIL,

    @Schema(description = "Collapse records sharing the same company name (normalised).")
    COMPANY,

    @Schema(description = "Collapse records sharing the same company domain.")
    DOMAIN,

    @Schema(description = "Collapse records sharing the same phone number (digits only).")
    PHONE
}
