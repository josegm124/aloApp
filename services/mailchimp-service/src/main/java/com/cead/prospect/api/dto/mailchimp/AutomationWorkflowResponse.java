package com.cead.prospect.api.dto.mailchimp;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

@Schema(name = "AutomationWorkflowResponse", description = "One automation (customer journey) workflow.")
public record AutomationWorkflowResponse(
        @Schema(description = "Mailchimp automation workflow id.") String workflowId,
        @Schema(description = "Workflow name, as set in Mailchimp.", example = "TXOne") String name,
        @Schema(description = "Mailchimp workflow status, e.g. 'sending', 'save', 'paused'.") String status,
        @Schema(description = "Audience this workflow targets.") String audienceId,
        @Schema(description = "Audience name.") String audienceName,
        @Schema(description = "When the workflow was created.") OffsetDateTime createTime) {}
