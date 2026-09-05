package com.cead.prospect.domain.model.mailchimp;

import java.time.OffsetDateTime;

/**
 * One email inside an automation workflow, from {@code GET /automations/{workflow_id}/emails}.
 *
 * <p>{@code id} here is what Mailchimp calls the email's own id — a value it also accepts as a
 * {@code campaign_id} on {@code GET /reports/{campaign_id}} and
 * {@code GET /reports/{campaign_id}/email-activity}, exactly like a regular campaign's id. That
 * equivalence is what lets an automation email be exported through the very same
 * {@code ExportMailchimpCampaignsUseCase} used for regular campaigns, unchanged.
 */
public record AutomationEmailSummary(
        String id,
        String workflowId,
        String title,
        String subjectLine,
        String status,
        OffsetDateTime sendTime,
        OffsetDateTime createTime) {}
