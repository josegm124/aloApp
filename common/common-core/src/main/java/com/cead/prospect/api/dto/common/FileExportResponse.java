package com.cead.prospect.api.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Where the generated file landed.
 *
 * <p>Embedded in every export response. Kept as its own type so that a future MCP tool can hand the
 * file to a client — by path today, by download endpoint later — without any export response
 * changing shape.
 */
@Schema(
        name = "FileExportResponse",
        description =
                "Metadata for the generated file. The dataset itself is in the file, not in this"
                        + " response.")
public record FileExportResponse(
        @Schema(
                        description = "File name, including the timestamp that makes it unique.",
                        example = "mailchimp_all_campaigns_2026-08-19T091530.xlsx")
                String fileName,
        @Schema(
                        description = "Absolute path on this machine. Open or read this to get the data.",
                        example =
                                "/Users/you/Downloads/prospect-automation/mailchimp/mailchimp_all_campaigns_2026-08-19T091530.xlsx")
                String filePath,
        @Schema(description = "Output format.", example = "XLSX") String format,
        @Schema(description = "Rows in the primary sheet.", example = "147") int records,
        @Schema(description = "File size in bytes.", example = "48213") long sizeBytes) {}
