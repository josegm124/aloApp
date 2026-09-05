package com.cead.prospect.api.dto.mailchimp;

import com.cead.prospect.domain.execution.ExecutionStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Result of exporting exactly one campaign: one file, described flat (no manifest wrapper). */
@Schema(
        name = "SingleCampaignExportResponse",
        description = "Outcome of exporting one campaign to its own .xlsx file.")
public record SingleCampaignExportResponse(
        @Schema(description = "Correlation id for this run.") String executionId,
        @Schema(description = "Mailchimp campaign id.", example = "abc123def4") String campaignId,
        @Schema(description = "Campaign name.", example = "August newsletter") String campaignName,
        @Schema(description = "Generated file name.") String fileName,
        @Schema(description = "Absolute path on this machine.") String filePath,
        @Schema(description = "Contact rows written, after deduplication.", example = "120")
                int records,
        @Schema(description = "SUCCESS or PARTIAL_SUCCESS.") ExecutionStatus status) {}
