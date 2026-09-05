package com.cead.prospect.domain.model.mailchimp;

import java.time.OffsetDateTime;

/**
 * A campaign as listed by {@code GET /campaigns}.
 *
 * <p>Internal model, deliberately decoupled from Mailchimp's wire format: only the fields this
 * application actually exports are kept, so a change in their payload touches the mapper and
 * nothing else.
 */
public record CampaignSummary(
        String id,
        String title,
        String subjectLine,
        String previewText,
        String type,
        String status,
        OffsetDateTime createTime,
        OffsetDateTime sendTime,
        int emailsSent,
        String listId,
        String listName,
        String archiveUrl) {

    /**
     * Whether a report exists for this campaign. Mailchimp only produces report data once a
     * campaign has been sent, so asking for a report on a draft is a wasted round trip.
     */
    public boolean hasReport() {
        return "sent".equalsIgnoreCase(status);
    }
}
