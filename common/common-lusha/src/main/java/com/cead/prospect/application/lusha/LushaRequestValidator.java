package com.cead.prospect.application.lusha;

import com.cead.prospect.config.LushaProperties;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.exception.ValidationException;
import org.springframework.stereotype.Component;

/**
 * Refuses a Lusha request before a single billable call is made.
 *
 * <p>Its own class because this is the boundary that protects the credit balance, and a boundary
 * worth protecting is worth testing in isolation. Every rule here fails <em>locally</em>: nothing in
 * this class talks to Lusha, so a rejected request costs nothing.
 */
@Component
public class LushaRequestValidator {

    private final LushaProperties properties;

    public LushaRequestValidator(LushaProperties properties) {
        this.properties = properties;
    }

    /**
     * Validates search criteria.
     *
     * @throws ValidationException with a message stating what to fix
     */
    public void validateCriteria(ProspectSearchCriteria criteria) {
        if (criteria == null || criteria.isEmpty()) {
            throw new ValidationException(
                    "At least one search filter is required. An unfiltered prospect search would"
                            + " match Lusha's entire database and every returned result is billed."
                            + " Supply at least one of: jobTitles, seniorities, departments,"
                            + " industries, companyNames, companyDomains, countries, companySizes,"
                            + " requiredDataPoints.",
                    "empty ProspectSearchCriteria rejected before calling Lusha");
        }

        if (criteria.maxContactsPerCompany() != null
                && (criteria.maxContactsPerCompany() < 1 || criteria.maxContactsPerCompany() > 20)) {
            throw new ValidationException(
                    "maxContactsPerCompany must be between 1 and 20 when supplied (got %d)."
                            .formatted(criteria.maxContactsPerCompany()));
        }
    }

    /** Validates the requested result ceiling and returns the effective value. */
    public int resolveMaxResults(Integer requested) {
        int ceiling = properties.maxRecordsPerRequest();
        if (requested == null) {
            return ceiling;
        }
        if (requested < 1) {
            throw new ValidationException("maxResults must be at least 1 when supplied.");
        }
        if (requested > ceiling) {
            throw new ValidationException(
                    ("maxResults %d exceeds the configured ceiling of %d. Raise"
                                    + " app.lusha.max-records-per-request if this is intended — the"
                                    + " limit exists because every result is billed.")
                            .formatted(requested, ceiling));
        }
        return requested;
    }

    /**
     * Checks the estimated reveal cost against the caller's budget <em>before</em> enrichment.
     *
     * <p>The estimate comes from Lusha's own {@code canReveal.credits}, returned by the (already
     * paid for) search, so it is their number rather than ours. Contacts already revealed for this
     * account report zero and are therefore free to re-enrich.
     */
    public void validateCreditBudget(int estimatedCredits, Integer maxRevealCredits) {
        if (maxRevealCredits == null) {
            return;
        }
        if (maxRevealCredits < 0) {
            throw new ValidationException("maxRevealCredits must not be negative.");
        }
        if (estimatedCredits > maxRevealCredits) {
            throw new com.cead.prospect.exception.CreditRiskException(
                    ("Revealing these contacts is estimated to cost %d Lusha credits, which exceeds"
                                    + " the limit of %d you set. Nothing was revealed and no reveal"
                                    + " credits were spent. Narrow the filters, lower maxResults, or"
                                    + " raise maxRevealCredits.")
                            .formatted(estimatedCredits, maxRevealCredits),
                    "estimated=%d budget=%d".formatted(estimatedCredits, maxRevealCredits));
        }
    }
}
