package com.cead.prospect.api.dto.mailchimp;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

@Schema(name = "AutomationEmailResponse", description = "One email inside an automation workflow.")
public record AutomationEmailResponse(
        @Schema(description = "The workflow this email belongs to.") String workflowId,
        @Schema(
                        description =
                                "This email's id. Valid as the campaignId path segment of "
                                        + "POST /api/v1/mailchimp/exports/automations/{workflowId}/emails/{emailId}.")
                String emailId,
        @Schema(description = "Email name, as set in Mailchimp.", example = "TXONE 2") String name,
        @Schema(description = "Subject line.") String subjectLine,
        @Schema(description = "Mailchimp email status, e.g. 'sent', 'save'.") String status,
        @Schema(description = "When this email was (or will be) sent.") OffsetDateTime sendTime,
        @Schema(description = "When this email was created.") OffsetDateTime createTime) {}
