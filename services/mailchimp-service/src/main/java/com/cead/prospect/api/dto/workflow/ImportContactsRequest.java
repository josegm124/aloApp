package com.cead.prospect.api.dto.workflow;

import com.cead.prospect.domain.dedup.DeduplicationField;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.util.List;

/**
 * Loads a prospect export file already on disk into a Mailchimp audience — created if it does not
 * already exist by that name — plus a fresh empty draft campaign.
 *
 * <p>{@code filePath} rather than a multipart upload: this backend and the file both live on the
 * same machine, so there is nothing to transfer — only a path to validate.
 */
@Schema(
        name = "ImportContactsRequest",
        description =
                "Load a previously-downloaded prospect export file into a Mailchimp audience and an"
                        + " empty draft campaign. Never contacts another provider — the file is read"
                        + " as-is.")
public record ImportContactsRequest(
        @Schema(
                        description =
                                "Absolute path to the .xlsx file to import (e.g. one written by the"
                                        + " Lusha service's prospect export). Must be under this"
                                        + " application's configured Lusha export directory.",
                        example =
                                "/Users/you/Downloads/prospect-automation/lusha/lusha_prospects_2026-08-19T102005.xlsx",
                        requiredMode = Schema.RequiredMode.REQUIRED)
                @NotBlank(message = "is required")
                String filePath,
        @Schema(
                        description =
                                "Destination Mailchimp audience. An existing audience with this exact"
                                        + " name (case-insensitive) is reused; otherwise a new one is"
                                        + " created. Requires app.mailchimp.audience-defaults to be"
                                        + " configured when a new audience is actually needed.",
                        example = "CISO Prospects — August 2026",
                        requiredMode = Schema.RequiredMode.REQUIRED)
                @NotBlank(message = "is required")
                String audienceName,
        @Schema(
                        description =
                                "Title of the empty draft campaign created for this audience. No"
                                        + " content and nothing is sent — finish it later in"
                                        + " Mailchimp.",
                        example = "CISO outreach — August 2026",
                        requiredMode = Schema.RequiredMode.REQUIRED)
                @NotBlank(message = "is required")
                String campaignName,
        @Schema(
                        description = "Column used to remove duplicates found in the file.",
                        defaultValue = "EMAIL")
                DeduplicationField deduplicateBy,
        @Schema(
                        description =
                                "Subscription status for contacts Mailchimp has never seen."
                                        + " Contacts that already exist keep their current status.",
                        allowableValues = {"subscribed", "pending", "transactional", "unsubscribed"},
                        defaultValue = "subscribed")
                String statusIfNew,
        @Schema(
                        description = "Mailchimp tags applied to every imported contact.",
                        example = "[\"lusha-import\", \"cybersecurity-q3\"]")
                List<String> tags) {}
