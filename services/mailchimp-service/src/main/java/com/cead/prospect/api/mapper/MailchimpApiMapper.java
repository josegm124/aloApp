package com.cead.prospect.api.mapper;

import com.cead.prospect.api.dto.mailchimp.AutomationEmailResponse;
import com.cead.prospect.api.dto.mailchimp.AutomationWorkflowResponse;
import com.cead.prospect.api.dto.mailchimp.MailchimpExportResponse;
import com.cead.prospect.api.dto.mailchimp.SingleCampaignExportResponse;
import com.cead.prospect.application.mailchimp.MailchimpExportResult;
import com.cead.prospect.domain.model.mailchimp.AutomationEmailSummary;
import com.cead.prospect.domain.model.mailchimp.AutomationWorkflowSummary;
import org.springframework.stereotype.Component;

/**
 * Converts use-case results into the public API shape.
 *
 * <p>A separate class so controllers stay thin. One campaign always produces one file; this class
 * only decides how that manifest is presented — as a list for the all-campaigns endpoint, flattened
 * to a single entry for the single-campaign endpoint.
 */
@Component
public class MailchimpApiMapper {

    /** All-campaigns endpoint: the full manifest. */
    public MailchimpExportResponse toManifestResponse(MailchimpExportResult result) {
        return new MailchimpExportResponse(
                result.executionId().value(),
                result.status(),
                result.campaignsRequested(),
                result.campaignsExported(),
                result.campaignsFailed(),
                result.recipientRowsExported(),
                result.duplicatesRemoved(),
                result.durationMs(),
                result.files().stream().map(this::toFileDto).toList());
    }

    /**
     * Single-campaign endpoint: flattens the (always one-element) manifest into a direct response.
     *
     * @throws IllegalStateException if the run produced no file — the controller only calls this
     *     after confirming success, so this only guards against a use-case contract violation.
     */
    public SingleCampaignExportResponse toSingleCampaignResponse(MailchimpExportResult result) {
        MailchimpExportResult.CampaignFileOutcome outcome =
                result.files().stream()
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new IllegalStateException(
                                                "Single-campaign export produced no file for"
                                                        + " executionId="
                                                        + result.executionId()));

        return new SingleCampaignExportResponse(
                result.executionId().value(),
                outcome.campaignId(),
                outcome.campaignName(),
                outcome.file().fileName(),
                outcome.file().absolutePath(),
                outcome.records(),
                result.status());
    }

    private MailchimpExportResponse.CampaignFileDto toFileDto(
            MailchimpExportResult.CampaignFileOutcome outcome) {
        return new MailchimpExportResponse.CampaignFileDto(
                outcome.campaignId(),
                outcome.campaignName(),
                outcome.file().fileName(),
                outcome.file().absolutePath(),
                outcome.records());
    }

    public AutomationWorkflowResponse toWorkflowResponse(AutomationWorkflowSummary summary) {
        return new AutomationWorkflowResponse(
                summary.id(),
                summary.title(),
                summary.status(),
                summary.listId(),
                summary.listName(),
                summary.createTime());
    }

    public AutomationEmailResponse toEmailResponse(AutomationEmailSummary summary) {
        return new AutomationEmailResponse(
                summary.workflowId(),
                summary.id(),
                summary.title(),
                summary.subjectLine(),
                summary.status(),
                summary.sendTime(),
                summary.createTime());
    }
}
