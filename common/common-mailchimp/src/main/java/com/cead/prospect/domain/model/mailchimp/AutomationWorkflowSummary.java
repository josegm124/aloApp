package com.cead.prospect.domain.model.mailchimp;

import java.time.OffsetDateTime;

/**
 * An automation (customer journey / classic automation) workflow, from {@code GET /automations}.
 *
 * <p>Distinct from {@link CampaignSummary}: automation workflows are never listed by {@code GET
 * /campaigns}, which is why an all-campaigns export never sees the emails inside them. Once one of
 * those emails' ids is known, though, it is a valid {@code campaign_id} for the Reports API — see
 * {@link AutomationEmailSummary}.
 */
public record AutomationWorkflowSummary(
        String id,
        String title,
        String status,
        String listId,
        String listName,
        OffsetDateTime createTime) {}
