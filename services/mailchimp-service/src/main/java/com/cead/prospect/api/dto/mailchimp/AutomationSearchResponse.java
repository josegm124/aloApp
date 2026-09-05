package com.cead.prospect.api.dto.mailchimp;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(
        name = "AutomationSearchResponse",
        description =
                "Result of resolving a workflow and/or email by name. Read `message` before "
                        + "acting: an ambiguous or empty match is reported there instead of guessed.")
public record AutomationSearchResponse(
        @Schema(description = "Workflows whose name matched, case-insensitive substring.")
                List<AutomationWorkflowResponse> workflowMatches,
        @Schema(
                        description =
                                "Emails whose name or subject line matched, within the single "
                                        + "resolved workflow. Empty if `workflow` did not resolve to"
                                        + " exactly one match, or `email` was not supplied.")
                List<AutomationEmailResponse> emailMatches,
        @Schema(description = "Human-readable summary of what matched, or why nothing did.")
                String message) {}
