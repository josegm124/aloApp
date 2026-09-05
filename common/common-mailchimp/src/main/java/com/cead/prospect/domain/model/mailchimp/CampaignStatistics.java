package com.cead.prospect.domain.model.mailchimp;

import java.time.OffsetDateTime;

/**
 * Aggregate performance of one sent campaign, from {@code GET /reports/{campaign_id}}.
 *
 * <p>Field names follow the Mailchimp report vocabulary so a user comparing the spreadsheet with
 * the Mailchimp UI sees the same terms.
 */
public record CampaignStatistics(
        String campaignId,
        String campaignTitle,
        String subjectLine,
        String previewText,
        String type,
        String listId,
        String listName,
        OffsetDateTime sendTime,
        int emailsSent,
        int abuseReports,
        int unsubscribed,
        int hardBounces,
        int softBounces,
        int syntaxErrors,
        int forwardsCount,
        int forwardsOpens,
        int opensTotal,
        int uniqueOpens,
        double openRate,
        OffsetDateTime lastOpen,
        int clicksTotal,
        int uniqueClicks,
        int uniqueSubscriberClicks,
        double clickRate,
        OffsetDateTime lastClick,
        double listOpenRate,
        double listClickRate,
        double listUnsubscribeRate,
        String deliveryStatus) {

    /** Total bounces, which Mailchimp reports only as its three separate components. */
    public int totalBounces() {
        return hardBounces + softBounces + syntaxErrors;
    }
}
