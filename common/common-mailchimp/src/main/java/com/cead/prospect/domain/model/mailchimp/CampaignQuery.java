package com.cead.prospect.domain.model.mailchimp;

import java.time.OffsetDateTime;

/**
 * Which campaigns to list.
 *
 * <p>Defaults to sent campaigns only, because only those have report data — asking Mailchimp for a
 * report on a draft is a guaranteed round trip to a 404.
 *
 * @param status Mailchimp campaign status, or {@code null} for all
 * @param sinceSendTime lower bound on send time, or {@code null}
 * @param beforeSendTime upper bound on send time, or {@code null}
 * @param maxCampaigns hard ceiling on how many campaigns to process, or {@code null} for no ceiling
 */
public record CampaignQuery(
        String status,
        OffsetDateTime sinceSendTime,
        OffsetDateTime beforeSendTime,
        Integer maxCampaigns) {

    public static CampaignQuery sentCampaigns() {
        return new CampaignQuery("sent", null, null, null);
    }
}
