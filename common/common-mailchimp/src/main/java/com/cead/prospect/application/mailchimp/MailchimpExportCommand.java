package com.cead.prospect.application.mailchimp;

import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.execution.Operation;
import java.time.OffsetDateTime;

/**
 * Input to the Mailchimp export use case.
 *
 * <p>One command type covers "all campaigns" and "one campaign" — the difference is only whether
 * {@code campaignId} is set. That is what lets the two HTTP endpoints and the scheduled job share a
 * single use case instead of maintaining three copies of the same orchestration.
 *
 * @param campaignId a single campaign, or {@code null} for every campaign matching the filters
 * @param deduplicateBy which column to collapse recipient rows on; {@code NONE} exports everything
 * @param includeRecipientActivity {@code null} falls back to configuration
 * @param operation which operation name appears in the log, so a scheduled run is distinguishable
 *     from an on-demand one
 */
public record MailchimpExportCommand(
        String campaignId,
        DeduplicationField deduplicateBy,
        Boolean includeRecipientActivity,
        String status,
        OffsetDateTime sinceSendTime,
        OffsetDateTime beforeSendTime,
        Integer maxCampaigns,
        Operation operation) {

    public MailchimpExportCommand {
        deduplicateBy = deduplicateBy == null ? DeduplicationField.NONE : deduplicateBy;
        operation =
                operation == null
                        ? (campaignId == null
                                ? Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT
                                : Operation.MAILCHIMP_SINGLE_CAMPAIGN_EXPORT)
                        : operation;
    }

    public boolean isSingleCampaign() {
        return campaignId != null && !campaignId.isBlank();
    }
}
