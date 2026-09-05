package com.cead.prospect.api;

import com.cead.prospect.api.dto.common.ApiErrorResponse;
import com.cead.prospect.api.dto.workflow.ImportContactsRequest;
import com.cead.prospect.api.dto.workflow.ImportContactsResponse;
import com.cead.prospect.api.mapper.FileResponseMapper;
import com.cead.prospect.application.workflow.ImportContactsFromFileCommand;
import com.cead.prospect.application.workflow.ImportContactsFromFileResult;
import com.cead.prospect.application.workflow.ImportContactsFromFileUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Loads a contacts file already on disk into Mailchimp. Never contacts another provider — the
 * file is read as-is, so this replaces what used to be a single combined
 * {@code lusha-to-mailchimp} call: an LLM (or a human) runs the search on the Lusha service first,
 * then hands the resulting {@code file.filePath} to this endpoint.
 */
@RestController
@RequestMapping("/api/v1/mailchimp/imports")
@Tag(
        name = "Mailchimp imports",
        description =
                "Load a contacts file already on disk into a Mailchimp audience and draft campaign."
                        + " Free — no other provider is contacted.")
public class MailchimpImportController {

    private final ImportContactsFromFileUseCase useCase;
    private final FileResponseMapper fileMapper;

    public MailchimpImportController(
            ImportContactsFromFileUseCase useCase, FileResponseMapper fileMapper) {
        this.useCase = useCase;
        this.fileMapper = fileMapper;
    }

    @PostMapping("/from-file")
    @Operation(
            summary = "Load a contacts file into a Mailchimp audience",
            description =
                    """
                    Reads a prospect file already on disk — typically written by the Lusha \
                    service's POST /api/v1/lusha/prospects/export — and loads its contacts into a \
                    Mailchimp audience, creating that audience and an empty draft campaign if they \
                    do not already exist by the given names.

                    WHEN TO USE: the user already has a prospect export file and wants those \
                    contacts turned into a Mailchimp audience and campaign — "load this file into \
                    a new audience called X", "upload the CISO export I just downloaded". This is \
                    also the second half of the old single-call "search Lusha and add to \
                    Mailchimp" flow: run the Lusha search first, then call this with the resulting \
                    file path.

                    WHEN NOT TO USE: the user wants a fresh prospect search — that is the Lusha \
                    service's job, not this one.

                    AUDIENCE: `audienceName` is matched case-insensitively against existing \
                    audiences. A match is reused as-is; no match creates a brand-new audience, which \
                    requires app.mailchimp.audience-defaults to be configured in application.yml \
                    first (contact address, permission reminder, campaign defaults) — see code 500 \
                    below.

                    CAMPAIGN: always created as an empty draft — no content, nothing sent. Finish it \
                    later in Mailchimp.

                    COST: free. This never contacts another provider, so nothing is spent here — any \
                    cost was already paid when the file was created.
                    """)
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description =
                        "The import ran. Check `status`; a PARTIAL_SUCCESS still imported most"
                                + " contacts."),
        @ApiResponse(
                responseCode = "400",
                description =
                        "The request is invalid, the file path is outside the allowed directory, or"
                                + " the file is not a readable export.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "404",
                description =
                        "createDraftCampaign referenced an audience that no longer exists. Code is"
                                + " AUDIENCE_NOT_FOUND.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "500",
                description =
                        "A new audience was needed but app.mailchimp.audience-defaults is not fully"
                                + " configured. Code is CONFIGURATION_ERROR; the message says what to"
                                + " set.",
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
    public ImportContactsResponse importFromFile(@RequestBody @Valid ImportContactsRequest request) {

        ImportContactsFromFileResult result =
                useCase.execute(
                        new ImportContactsFromFileCommand(
                                request.filePath(),
                                request.audienceName(),
                                request.campaignName(),
                                request.deduplicateBy(),
                                request.statusIfNew(),
                                request.tags()));

        return new ImportContactsResponse(
                result.executionId().value(),
                result.status(),
                fileMapper.toFileResponse(result.file()),
                result.audienceId(),
                result.audienceName(),
                result.audienceCreated(),
                result.campaignId(),
                result.campaignName(),
                result.prospectsFound(),
                result.duplicatesRemoved(),
                result.contactsAttempted(),
                result.contactsCreated(),
                result.contactsUpdated(),
                result.contactsSkipped(),
                result.contactsFailed(),
                result.durationMs(),
                result.outcomes().stream()
                        .limit(ImportContactsResponse.SAMPLE_LIMIT)
                        .map(
                                o ->
                                        new ImportContactsResponse.ContactImportOutcome(
                                                o.email(), o.status().name(), o.detail()))
                        .toList());
    }
}
