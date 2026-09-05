package com.cead.prospect.api.dto.mailchimp;

import com.cead.prospect.domain.dedup.DeduplicationField;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import java.time.OffsetDateTime;

/**
 * Options for a Mailchimp export. Every field is optional; an empty body {@code {}} is valid and
 * exports all sent campaigns with recipient activity and no deduplication.
 */
@Schema(
        name = "MailchimpExportRequest",
        description =
                "Options for a Mailchimp campaign export. All fields are optional — send {} for"
                        + " sensible defaults (all sent campaigns, recipient activity included, no"
                        + " deduplication).")
public record MailchimpExportRequest(
        @Schema(
                        description =
                                "Column used to collapse duplicate recipient rows. Omit or use NONE"
                                        + " to export every row.",
                        defaultValue = "NONE")
                DeduplicationField deduplicateBy,
        @Schema(
                        description =
                                "Whether to also download per-recipient activity (opens, clicks,"
                                        + " bounces). Costs one extra paginated call per campaign."
                                        + " Set false for a fast, campaign-level-only export.",
                        defaultValue = "true")
                Boolean includeRecipientActivity,
        @Schema(
                        description =
                                "Mailchimp campaign status to include. Only 'sent' campaigns have"
                                        + " report data, which is why it is the default.",
                        allowableValues = {"sent", "save", "paused", "schedule", "sending"},
                        defaultValue = "sent")
                String status,
        @Schema(
                        description = "Only campaigns sent at or after this instant.",
                        example = "2026-01-01T00:00:00Z")
                OffsetDateTime sinceSendTime,
        @Schema(
                        description = "Only campaigns sent before this instant.",
                        example = "2026-08-19T00:00:00Z")
                OffsetDateTime beforeSendTime,
        @Schema(
                        description =
                                "Hard cap on how many campaigns to process, newest first. Useful to"
                                        + " keep a first exploratory run quick.",
                        example = "10")
                @Min(value = 1, message = "must be at least 1")
                Integer maxCampaigns) {

    public DeduplicationField deduplicateByOrDefault() {
        return deduplicateBy == null ? DeduplicationField.NONE : deduplicateBy;
    }
}
