package com.cead.prospect.lambda;

import com.cead.prospect.application.mailchimp.MailchimpExportCommand;
import com.cead.prospect.domain.dedup.DeduplicationField;
import java.time.OffsetDateTime;

/** Mirrors {@link MailchimpExportCommand} 1:1 - pure structural mapping, no business logic. */
public record MailchimpExportLambdaRequest(
        String campaignId,
        DeduplicationField deduplicateBy,
        Boolean includeRecipientActivity,
        String status,
        OffsetDateTime sinceSendTime,
        OffsetDateTime beforeSendTime,
        Integer maxCampaigns) {

    public MailchimpExportCommand toCommand() {
        return new MailchimpExportCommand(
                campaignId, deduplicateBy, includeRecipientActivity, status, sinceSendTime, beforeSendTime,
                maxCampaigns, null);
    }
}
