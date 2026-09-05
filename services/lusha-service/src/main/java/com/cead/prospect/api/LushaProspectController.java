package com.cead.prospect.api;

import com.cead.prospect.api.dto.common.ApiErrorResponse;
import com.cead.prospect.api.dto.lusha.LushaExportResponse;
import com.cead.prospect.api.dto.lusha.LushaProspectSearchRequest;
import com.cead.prospect.api.mapper.LushaApiMapper;
import com.cead.prospect.application.lusha.ExportLushaProspectsUseCase;
import com.cead.prospect.application.port.LushaClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP entry points for Lusha prospecting.
 *
 * <p>Strictly on demand. Nothing in this package is scheduled and nothing runs at startup, because
 * every search result and every revealed field is billed to the account.
 */
@RestController
@RequestMapping("/api/v1/lusha")
@Tag(
        name = "Lusha prospecting",
        description =
                "Search Lusha for prospects and export them. WARNING: these operations consume"
                        + " Lusha credits. Searching bills per result; unlocking emails or phones"
                        + " bills again per contact per field. Nothing here runs automatically —"
                        + " every call is an explicit, deliberate spend.")
public class LushaProspectController {

    private final ExportLushaProspectsUseCase useCase;
    private final LushaApiMapper mapper;
    private final LushaClient lushaClient;

    public LushaProspectController(
            ExportLushaProspectsUseCase useCase, LushaApiMapper mapper, LushaClient lushaClient) {
        this.useCase = useCase;
        this.mapper = mapper;
        this.lushaClient = lushaClient;
    }

    @PostMapping("/prospects/export")
    @Operation(
            summary = "Search Lusha for prospects and export them to a file",
            description =
                    """
                    Searches Lusha with the supplied filters, optionally unlocks contact details, \
                    and writes the result to an .xlsx file under \
                    ~/Downloads/prospect-automation/lusha/.

                    WHEN TO USE: the user asked to find prospects — "find CTOs in cybersecurity \
                    companies", "search Lusha for security directors at these companies".

                    WHEN NOT TO USE: the user wants Mailchimp campaign data (use the Mailchimp \
                    endpoints), or wants the prospects added to a mailing list as well (use \
                    POST /api/v1/workflows/lusha-to-mailchimp, which does both in one pass and \
                    only pays once).

                    COST — READ THIS BEFORE CALLING:
                      * The search itself is billed per result returned.
                      * `reveal` is what unlocks emails and phones, and each listed field is \
                        billed again per contact. LEAVE `reveal` EMPTY unless the user actually \
                        needs contact details.
                      * `deduplicateBy` is applied BEFORE unlocking, so deduplicating by COMPANY \
                        directly reduces the bill.
                      * Set `maxRevealCredits` to cap the spend. If the estimate exceeds it the \
                        run stops before unlocking anything and returns LUSHA_CREDIT_RISK.
                      * Set `maxResults` while exploring; it bounds how much the search costs.

                    FILTERS: at least one is required. Each is independently optional — one, two, \
                    or several is fine. Unknown seniority values are rejected before the search \
                    runs; call GET /api/v1/lusha/filters/{filterType} to discover valid values \
                    for free.

                    RETRIES: never retry a failed export blindly. If it returns 402 or \
                    LUSHA_CREDIT_RISK, report it to the user instead.
                    """)
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description =
                        "The search ran and the file was written. `totalCreditsCharged` reports what"
                                + " it cost."),
        @ApiResponse(
                responseCode = "400",
                description =
                        "The filters are invalid or insufficient. Nothing was searched and NO"
                                + " credits were consumed. Code is VALIDATION_ERROR.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "402",
                description =
                        "Refused on cost grounds: either the estimate exceeded maxRevealCredits, or"
                                + " Lusha reported insufficient credits. Code is"
                                + " LUSHA_CREDIT_RISK. Do not retry — tell the user.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "429",
                description = "Lusha rate limit reached. Wait before retrying.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "502",
                description = "Lusha rejected the credentials or failed.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class))),
        @ApiResponse(
                responseCode = "503",
                description = "No Lusha API key is registered in the macOS Keychain.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public LushaExportResponse exportProspects(
            @RequestBody @Valid LushaProspectSearchRequest request) {
        return mapper.toResponse(useCase.execute(mapper.toCommand(request)));
    }

    @GetMapping("/filters/{filterType}")
    @Operation(
            summary = "List the values Lusha accepts for a filter",
            description =
                    """
                    Returns the valid values for one prospecting filter.

                    WHEN TO USE: before building a search, to check that a seniority or department \
                    name will be accepted — particularly for `seniority`, which Lusha keys \
                    numerically and which is rejected outright if the name does not match.

                    WHEN NOT TO USE: for `locations`, without also supplying `query` — that filter \
                    requires a search term of 2-256 characters.

                    COST: free. This is discovery; it consumes no Lusha credits.
                    """)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The accepted values."),
        @ApiResponse(
                responseCode = "400",
                description = "Unknown filter type, or a required `query` was missing.",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    })
    public List<LushaClient.FilterValue> filterValues(
            @Parameter(
                            description = "Filter type to describe.",
                            example = "seniority",
                            schema =
                                    @Schema(
                                            allowableValues = {
                                                "departments",
                                                "seniority",
                                                "existingDataPoints",
                                                "countries",
                                                "locations"
                                            }))
                    @PathVariable
                    String filterType,
            @Parameter(
                            description =
                                    "Search term. Required for `locations` (2-256 characters),"
                                            + " ignored by the others.")
                    @RequestParam(required = false)
                    String query) {
        return lushaClient.filterValues(filterType, query);
    }
}
