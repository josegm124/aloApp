package com.cead.prospect.lambda;

import com.cead.prospect.application.mailchimp.MailchimpExportResult;
import java.util.List;

record MailchimpExportData(
        String executionId,
        String status,
        int campaignsRequested,
        int campaignsExported,
        int campaignsFailed,
        int recipientRowsExported,
        int duplicatesRemoved,
        long durationMs,
        List<CampaignFile> files) {

    record CampaignFile(String campaignId, String campaignName, String fileName, int records) {}

    static MailchimpExportData from(MailchimpExportResult result) {
        return new MailchimpExportData(
                result.executionId().value(),
                result.status().name(),
                result.campaignsRequested(),
                result.campaignsExported(),
                result.campaignsFailed(),
                result.recipientRowsExported(),
                result.duplicatesRemoved(),
                result.durationMs(),
                result.files().stream()
                        .map(f -> new CampaignFile(f.campaignId(), f.campaignName(), f.file().fileName(), f.records()))
                        .toList());
    }
}
