package com.cead.prospect.domain.model.lusha;

import com.cead.prospect.domain.dedup.DeduplicableRecord;
import java.util.List;

/**
 * A prospect, at either stage of the Lusha flow.
 *
 * <p>One type covers both the free-ish search preview and the paid enriched record. {@link
 * #revealed} says which one you are holding: before enrichment {@code email} and {@code phone} are
 * null and {@link #availableDataPoints} tells you what <em>could</em> be unlocked and
 * {@link #estimatedRevealCredits} what it would cost.
 *
 * <p>Modelling both stages together is what makes "search now, decide, enrich later" expressible
 * without a second parallel model.
 */
public record Prospect(
        String lushaContactId,
        String firstName,
        String lastName,
        String fullName,
        String jobTitle,
        List<String> departments,
        String seniority,
        String companyId,
        String companyName,
        String companyDomain,
        String companyIndustry,
        String country,
        String state,
        String city,
        String linkedinUrl,
        String email,
        String emailType,
        String emailConfidence,
        List<String> additionalEmails,
        String phone,
        String phoneType,
        Boolean doNotCall,
        List<String> additionalPhones,
        boolean revealed,
        List<String> availableDataPoints,
        int estimatedRevealCredits,
        String errorCode,
        String errorMessage)
        implements DeduplicableRecord {

    public Prospect {
        departments = departments == null ? List.of() : List.copyOf(departments);
        additionalEmails = additionalEmails == null ? List.of() : List.copyOf(additionalEmails);
        additionalPhones = additionalPhones == null ? List.of() : List.copyOf(additionalPhones);
        availableDataPoints =
                availableDataPoints == null ? List.of() : List.copyOf(availableDataPoints);
    }

    @Override
    public String company() {
        return companyName;
    }

    @Override
    public String domain() {
        return companyDomain;
    }

    /** True when Lusha reported a per-contact error instead of data. */
    public boolean hasError() {
        return errorCode != null && !errorCode.isBlank();
    }

    /** Whether this prospect can be imported into a mailing audience. */
    public boolean hasUsableEmail() {
        return email != null && !email.isBlank();
    }

    /** Whether Lusha says an email exists to unlock — checked before paying to find out. */
    public boolean emailIsAvailable() {
        return availableDataPoints.contains("emails");
    }

    /** Merges an enrichment result onto a search preview, keeping the preview's context. */
    public Prospect mergedWith(Prospect enriched) {
        return new Prospect(
                lushaContactId,
                or(enriched.firstName, firstName),
                or(enriched.lastName, lastName),
                or(enriched.fullName, fullName),
                or(enriched.jobTitle, jobTitle),
                enriched.departments.isEmpty() ? departments : enriched.departments,
                or(enriched.seniority, seniority),
                or(enriched.companyId, companyId),
                or(enriched.companyName, companyName),
                or(enriched.companyDomain, companyDomain),
                or(enriched.companyIndustry, companyIndustry),
                or(enriched.country, country),
                or(enriched.state, state),
                or(enriched.city, city),
                or(enriched.linkedinUrl, linkedinUrl),
                enriched.email,
                enriched.emailType,
                enriched.emailConfidence,
                enriched.additionalEmails,
                enriched.phone,
                enriched.phoneType,
                enriched.doNotCall,
                enriched.additionalPhones,
                true,
                availableDataPoints,
                estimatedRevealCredits,
                enriched.errorCode,
                enriched.errorMessage);
    }

    private static String or(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }
}
