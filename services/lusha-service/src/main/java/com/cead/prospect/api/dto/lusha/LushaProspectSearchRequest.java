package com.cead.prospect.api.dto.lusha;

import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.model.lusha.CompanySizeRange;
import com.cead.prospect.domain.model.lusha.RevealField;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import java.util.List;

/**
 * Filters for a Lusha prospect search.
 *
 * <p>Every filter is optional and independently omittable — send one, three, or any combination.
 * Only the filters actually present are forwarded to Lusha; omitted ones are not sent as empty
 * values.
 *
 * <p>At least one filter is required overall: an unfiltered search would match Lusha's whole
 * database and every result is billed.
 */
@Schema(
        name = "LushaProspectSearchRequest",
        description =
                "Filters for a Lusha prospect search. Each filter is optional on its own, but at"
                        + " least one must be supplied. IMPORTANT: `reveal` controls spending —"
                        + " leave it empty to search without unlocking (and paying for) contact"
                        + " details.")
public record LushaProspectSearchRequest(
        @Schema(
                        description =
                                "Job titles to match, as free text. Lusha matches these loosely, so"
                                        + " 'CTO' also finds 'Chief Technology Officer'.",
                        example = "[\"CTO\", \"CISO\", \"Security Director\"]")
                List<String> jobTitles,
        @Schema(
                        description =
                                "Seniority levels by name. Validated against Lusha's own accepted"
                                        + " values before the search runs; an unknown value is"
                                        + " rejected with the accepted list. Call GET"
                                        + " /api/v1/lusha/filters/seniority to see them.",
                        example = "[\"Vice President\", \"Director\"]")
                List<String> seniorities,
        @Schema(
                        description = "Departments the contact belongs to.",
                        example = "[\"Engineering\", \"Information Technology\"]")
                List<String> departments,
        @Schema(
                        description =
                                "Industries of the contact's COMPANY. Note this is a company-level"
                                        + " filter in Lusha, not a contact attribute.",
                        example = "[\"Cybersecurity\", \"Information Technology\"]")
                List<String> industries,
        @Schema(
                        description = "Company names to restrict the search to.",
                        example = "[\"Company A\", \"Company B\"]")
                List<String> companyNames,
        @Schema(
                        description =
                                "Company domains to restrict the search to. More reliable than"
                                        + " names when you know them.",
                        example = "[\"acme.com\"]")
                List<String> companyDomains,
        @Schema(description = "Countries, by name or ISO-2 code.", example = "[\"United States\"]")
                List<String> countries,
        @Schema(description = "Employee-count bands the company must fall into.")
                List<CompanySizeRange> companySizes,
        @Schema(
                        description =
                                "Only return contacts for which Lusha already holds these data"
                                        + " points. Useful to avoid paying to reveal contacts with"
                                        + " no email.",
                        example = "[\"work_email\"]")
                List<String> requiredDataPoints,
        @Schema(description = "Company domains to exclude, e.g. your own or competitors'.")
                List<String> excludedCompanyDomains,
        @Schema(
                        description =
                                "Cap on contacts returned per company (1-20). Useful for broad"
                                        + " industry searches where one contact per company is"
                                        + " enough.",
                        example = "2")
                Integer maxContactsPerCompany,
        @Schema(
                        description =
                                "WHICH DATA TO UNLOCK, AND THEREFORE WHAT YOU PAY FOR. Empty or"
                                        + " omitted = search only: you get names, titles and"
                                        + " companies but NO emails or phones, and no reveal"
                                        + " credits are spent. Each listed field is billed"
                                        + " separately per contact.")
                List<RevealField> reveal,
        @Schema(
                        description =
                                "Column used to remove duplicates. Applied BEFORE enrichment, so"
                                        + " deduplicating by COMPANY reduces what you pay to"
                                        + " reveal.",
                        defaultValue = "NONE")
                DeduplicationField deduplicateBy,
        @Schema(
                        description =
                                "Maximum contacts to return. Every result is billed, so keep this"
                                        + " tight while exploring.",
                        example = "100")
                @Min(value = 1, message = "must be at least 1")
                Integer maxResults,
        @Schema(
                        description =
                                "Hard budget for reveal credits. If the estimate exceeds it the run"
                                        + " stops before revealing anything and returns"
                                        + " LUSHA_CREDIT_RISK. Strongly recommended whenever"
                                        + " `reveal` is set.",
                        example = "50")
                @Min(value = 0, message = "must not be negative")
                Integer maxRevealCredits) {}
