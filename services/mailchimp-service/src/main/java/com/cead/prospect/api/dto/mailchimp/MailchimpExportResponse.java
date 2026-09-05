package com.cead.prospect.api.dto.mailchimp;

import com.cead.prospect.domain.execution.ExecutionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Result of exporting all matching campaigns: a manifest, since one campaign produces one file.
 *
 * <p>There is no single dataset to inline here — {@code filesGenerated} files exist on disk, one
 * per campaign. Each entry in {@code files} is enough to locate and identify its file without
 * opening it.
 */
@Schema(
        name = "MailchimpExportResponse",
        description =
                "Outcome of an all-campaigns export. One file is written per campaign; this is the"
                        + " manifest listing every file produced.")
public record MailchimpExportResponse(
        @Schema(
                        description =
                                "Correlation id for this run. Use it to find the run in"
                                        + " execution.log.",
                        example = "9d1f7c2e-8b1a-4a76-9a2f-3c5e6d7f8a90")
                String executionId,
        @Schema(
                        description =
                                "SUCCESS when every requested campaign was exported;"
                                        + " PARTIAL_SUCCESS when some campaigns failed.")
                ExecutionStatus status,
        @Schema(description = "How many campaigns the run set out to export.", example = "48")
                int campaignsProcessed,
        @Schema(description = "How many .xlsx files were written — one per exported campaign.",
                        example = "47")
                int filesGenerated,
        @Schema(
                        description =
                                "How many campaigns failed and therefore have no file. Above zero"
                                        + " means status is PARTIAL_SUCCESS.",
                        example = "1")
                int campaignsFailed,
        @Schema(description = "Total recipient rows across every file, after deduplication.",
                        example = "12045")
                int recipientRowsExported,
        @Schema(description = "Total rows removed by deduplication, across every file.", example = "318")
                int duplicatesRemoved,
        @Schema(description = "Wall-clock duration in milliseconds.", example = "18240")
                long durationMs,
        @Schema(description = "One entry per file written.") List<CampaignFileDto> files) {

    @Schema(name = "CampaignFileDto", description = "One campaign's generated file.")
    public record CampaignFileDto(
            @Schema(description = "Mailchimp campaign id.", example = "abc123def4") String campaignId,
            @Schema(description = "Campaign name.", example = "August newsletter") String campaignName,
            @Schema(
                            description = "File name, including the timestamp that makes it unique.",
                            example = "mailchimp_campaign_abc123def4_august-newsletter_2026-08-20T113000.xlsx")
                    String fileName,
            @Schema(description = "Absolute path on this machine.") String filePath,
            @Schema(description = "Contact rows in this file.", example = "120") int records) {}
}
