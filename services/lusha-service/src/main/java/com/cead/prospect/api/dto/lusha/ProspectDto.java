package com.cead.prospect.api.dto.lusha;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * One prospect, at whichever stage the run reached.
 *
 * <p>{@code revealed} is the field to check first: when it is false, {@code email} and {@code phone}
 * are null because nothing was unlocked, not because Lusha has no data. {@code availableDataPoints}
 * says what could still be unlocked.
 */
@Schema(
        name = "ProspectDto",
        description =
                "A prospect from Lusha. When `revealed` is false, email and phone are null because"
                        + " no reveal credits were spent — check `availableDataPoints` to see what"
                        + " could be unlocked.")
public record ProspectDto(
        @Schema(description = "Stable Lusha contact id. Reusable in later enrichment calls.")
                String lushaContactId,
        @Schema(description = "First name.") String firstName,
        @Schema(description = "Last name.") String lastName,
        @Schema(description = "Job title.") String jobTitle,
        @Schema(description = "Seniority level.") String seniority,
        @Schema(description = "Departments.") List<String> departments,
        @Schema(description = "Company name.") String companyName,
        @Schema(description = "Company domain.") String companyDomain,
        @Schema(description = "Company industry.") String companyIndustry,
        @Schema(description = "Country.") String country,
        @Schema(description = "City.") String city,
        @Schema(description = "LinkedIn profile URL.") String linkedinUrl,
        @Schema(description = "Primary email, present only when EMAILS was revealed.") String email,
        @Schema(description = "Primary phone, present only when PHONES was revealed.") String phone,
        @Schema(description = "Whether contact details were unlocked for this prospect.")
                boolean revealed,
        @Schema(
                        description =
                                "Data Lusha holds and could unlock, e.g. [\"emails\",\"phones\"].")
                List<String> availableDataPoints,
        @Schema(description = "Lusha credits it would cost to unlock this contact. 0 if already paid for.")
                int estimatedRevealCredits,
        @Schema(description = "Per-contact error code, when Lusha reported one.") String errorCode) {}
