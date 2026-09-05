package com.cead.prospect.api;

import com.cead.prospect.api.dto.common.ApiErrorResponse;
import com.cead.prospect.api.dto.mailchimp.MailchimpExportRequest;
import com.cead.prospect.api.dto.mailchimp.MailchimpExportResponse;
import com.cead.prospect.api.dto.mailchimp.SingleCampaignExportResponse;
import com.cead.prospect.api.mapper.MailchimpApiMapper;
import com.cead.prospect.application.mailchimp.ExportMailchimpCampaignsUseCase;
import com.cead.prospect.application.mailchimp.MailchimpExportCommand;
import com.cead.prospect.application.mailchimp.MailchimpExportResult;
import com.cead.prospect.application.port.MailchimpClient;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP entry points for Mailchimp reporting.
 *
 * <p>Controllers here do three things and nothing else: accept a request, translate it into a
 * command, and translate the result back. All orchestration lives in
 * {@link ExportMailchimpCampaignsUseCase}, which the scheduled job calls directly — so the
 * scheduled and on-demand paths cannot diverge.
 *
 * <p>Note the domain type {@code com.cead.prospect.domain.execution.Operation} is written out in
 * full below: Swagger's {@code @Operation} annotation owns the simple name in this file.
 */
@RestController
@RequestMapping("/api/v1/mailchimp/exports")
@Tag(
        name = "Mailchimp exports",
        description =
                "Download Mailchimp campaign statistics into an .xlsx file. These operations are"
                        + " free: Mailchimp does not charge per API call, so they are safe to"
                        + " repeat.")
public class MailchimpExportController {

    private final ExportMailchimpCampaignsUseCase useCase;
    private final MailchimpApiMapper mapper;
    private final MailchimpClient mailchimpClient;

    public MailchimpExportController(
            ExportMailchimpCampaignsUseCase useCase,
            MailchimpApiMapper mapper,
            MailchimpClient mailchimpClient) {
        this.useCase = useCase;
        this.mapper = mapper;
        this.mailchimpClient = mailchimpClient;
    }

    @PostMapping("/campaigns")
    @Operation(
            summary = "Export statistics for all campaigns",
            description =
                    """
                    Downloads every campaign matching the filters, together with its recipient-level \
                    activity, and writes ONE .xlsx FILE PER CAMPAIGN under \
                    ~/Downloads/prospect-automation/mailchimp/.

                    WHEN TO USE: the user asked for their campaign statistics in general — \
                    "download the stats for all my Mailchimp campaigns", "export last quarter's \
                    campaigns", "give me the campaigns without duplicate emails".

                    WHEN NOT TO USE: the user named one specific campaign. Use \
                    POST /api/v1/mailchimp/exports/campaigns/{campaignId} instead — it is one \
                    call rather than a full listing.

                    DEDUPLICATION: `deduplicateBy` collapses recipient rows WITHIN each campaign's \
                    file only, never across campaigns. EMAIL keeps one row per person, COMPANY one \
                    row per company. Records with no value for the chosen column are always kept.

                    COST: free. Mailchimp does not bill per API call.

                    RESULT: the response is a manifest — `files` lists every .xlsx written, one per \
                    campaign, with its own campaignId, fileName, filePath and record count.
                    """)
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description =
                        "The file was written. Check `status`: PARTIAL_SUCCESS means some campaigns"
                                + " failed and `campaignsFailed` says how many."),
        @ApiResponse(
                responseCode = "400",
                description = "The request is invalid. Nothing was downloaded.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "502",
                description =
                        "Mailchimp rejected the stored credentials or failed. Code is"
                                + " AUTHENTICATION_ERROR or EXTERNAL_API_ERROR.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "503",
                description =
                        "No Mailchimp credential is registered in the macOS Keychain. Code is"
                                + " SECRET_NOT_FOUND; the message says how to register it.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public MailchimpExportResponse exportAllCampaigns(
            @RequestBody(required = false) @Valid MailchimpExportRequest request) {

        MailchimpExportRequest effective =
                request == null ? new MailchimpExportRequest(null, null, null, null, null, null) : request;

        MailchimpExportResult result =
                useCase.execute(
                        new MailchimpExportCommand(
                                null,
                                effective.deduplicateByOrDefault(),
                                effective.includeRecipientActivity(),
                                effective.status(),
                                effective.sinceSendTime(),
                                effective.beforeSendTime(),
                                effective.maxCampaigns(),
                                com.cead.prospect.domain.execution.Operation
                                        .MAILCHIMP_ALL_CAMPAIGNS_EXPORT));

        return mapper.toManifestResponse(result);
    }

    @PostMapping("/campaigns/{campaignId}")
    @Operation(
            summary = "Export statistics for one campaign",
            description =
                    """
                    Downloads the report for a single campaign and writes it to its own .xlsx file.

                    WHEN TO USE: the user named a specific campaign — "download campaign abc123", \
                    "how did the August newsletter perform?" (once you know its id).

                    WHEN NOT TO USE: you do not know the campaign id. Export all campaigns first \
                    and read the ids from the `files[].campaignId` manifest entries.

                    FILTERS: `status`, `sinceSendTime`, `beforeSendTime` and `maxCampaigns` in the \
                    body are ignored here — the campaign is already fully identified by the path.

                    COST: free. Mailchimp does not bill per API call.
                    """)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The file was written."),
        @ApiResponse(
                responseCode = "404",
                description =
                        "No such campaign in this account. Code is CAMPAIGN_NOT_FOUND. Do not"
                                + " retry with the same id.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "502",
                description = "Mailchimp rejected the credentials or failed.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "503",
                description = "No Mailchimp credential is registered in the macOS Keychain.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public SingleCampaignExportResponse exportSingleCampaign(
            @Parameter(
                            description =
                                    "Mailchimp campaign id, as shown in the `files[].campaignId`"
                                            + " entries of an all-campaigns export.",
                            example = "abc123def4",
                            required = true)
                    @PathVariable
                    String campaignId,
            @RequestBody(required = false) @Valid MailchimpExportRequest request) {

        MailchimpExportRequest effective =
                request == null ? new MailchimpExportRequest(null, null, null, null, null, null) : request;

        MailchimpExportResult result =
                useCase.execute(
                        new MailchimpExportCommand(
                                campaignId,
                                effective.deduplicateByOrDefault(),
                                effective.includeRecipientActivity(),
                                null,
                                null,
                                null,
                                null,
                                com.cead.prospect.domain.execution.Operation
                                        .MAILCHIMP_SINGLE_CAMPAIGN_EXPORT));

        return mapper.toSingleCampaignResponse(result);
    }

    @PostMapping("/automations/{workflowId}/emails/{emailId}")
    @Operation(
            summary = "Export statistics for one automation email",
            description =
                    """
                    Downloads the report for one email inside an automation (customer journey / \
                    classic automation) workflow — not a regular campaign — and writes it to its own \
                    .xlsx file, with the exact same column schema as a regular campaign export.

                    WHY THIS EXISTS: automation emails are never returned by GET /campaigns, so the \
                    regular export endpoints above never see them. Mailchimp's Reports API, however, \
                    accepts an automation email's id as a campaign_id transparently — this endpoint is \
                    exactly POST /api/v1/mailchimp/exports/campaigns/{campaignId}, aimed at that id.

                    WHEN TO USE: the user asked for an automation/flow email specifically — "download \
                    the TXOne welcome email stats".

                    WHEN NOT TO USE: you only know the workflow's and email's NAMES, not their ids. \
                    Call GET /api/v1/mailchimp/automations/search first to resolve workflowId/emailId.

                    COST: free. Mailchimp does not bill per API call.
                    """)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The file was written."),
        @ApiResponse(
                responseCode = "404",
                description =
                        "No such email in this workflow. Code is AUTOMATION_NOT_FOUND. Do not retry"
                                + " with the same ids.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "502",
                description = "Mailchimp rejected the stored credentials or failed.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "503",
                description = "No Mailchimp credential is registered in the macOS Keychain.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public SingleCampaignExportResponse exportAutomationEmail(
            @Parameter(
                            description = "Workflow id, from GET /api/v1/mailchimp/automations.",
                            required = true)
                    @PathVariable
                    String workflowId,
            @Parameter(
                            description =
                                    "Email id, from GET /api/v1/mailchimp/automations/{workflowId}/emails.",
                            required = true)
                    @PathVariable
                    String emailId,
            @RequestBody(required = false) @Valid MailchimpExportRequest request) {

        // Verified up front (one free call) so a mismatched workflowId/emailId pair reports
        // AUTOMATION_NOT_FOUND with both ids in the message, rather than a confusing
        // CAMPAIGN_NOT_FOUND from deep inside the shared export use case.
        boolean belongsToWorkflow =
                mailchimpClient.listAutomationEmails(workflowId).stream()
                        .anyMatch(e -> emailId.equals(e.id()));
        if (!belongsToWorkflow) {
            throw new ResourceNotFoundException(
                    ErrorCode.AUTOMATION_NOT_FOUND,
                    "No email with id '%s' was found in workflow '%s'.".formatted(emailId, workflowId),
                    "workflowId=%s emailId=%s".formatted(workflowId, emailId));
        }

        MailchimpExportRequest effective =
                request == null ? new MailchimpExportRequest(null, null, null, null, null, null) : request;

        MailchimpExportResult result =
                useCase.execute(
                        new MailchimpExportCommand(
                                emailId,
                                effective.deduplicateByOrDefault(),
                                effective.includeRecipientActivity(),
                                null,
                                null,
                                null,
                                null,
                                com.cead.prospect.domain.execution.Operation
                                        .MAILCHIMP_AUTOMATION_EMAIL_EXPORT));

        return mapper.toSingleCampaignResponse(result);
    }
}
