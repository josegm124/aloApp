package com.cead.prospect.domain.model.lusha;

import java.util.List;

/**
 * This application's own prospect filter vocabulary.
 *
 * <p>Intentionally phrased in business terms ("industries", "job titles") rather than Lusha's wire
 * terms. The adapter is responsible for the translation — including the fact that <em>industry is a
 * company attribute in Lusha, not a contact one</em>, and that seniority is sent as numeric ids
 * rather than names.
 *
 * <p>Every field is optional and independently omittable. Only the criteria actually supplied are
 * forwarded, so an empty list and a null both mean "do not filter on this", and neither produces an
 * empty filter object in the outgoing request.
 */
public record ProspectSearchCriteria(
        List<String> jobTitles,
        List<String> seniorities,
        List<String> departments,
        List<String> industries,
        List<String> companyNames,
        List<String> companyDomains,
        List<String> countries,
        List<CompanySizeRange> companySizes,
        List<String> requiredDataPoints,
        List<String> excludedCompanyDomains,
        Integer maxContactsPerCompany) {

    public ProspectSearchCriteria {
        jobTitles = clean(jobTitles);
        seniorities = clean(seniorities);
        departments = clean(departments);
        industries = clean(industries);
        companyNames = clean(companyNames);
        companyDomains = clean(companyDomains);
        countries = clean(countries);
        companySizes = companySizes == null ? List.of() : List.copyOf(companySizes);
        requiredDataPoints = clean(requiredDataPoints);
        excludedCompanyDomains = clean(excludedCompanyDomains);
    }

    /** Drops nulls, blanks and duplicates so an "empty" filter never reaches the provider. */
    private static List<String> clean(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(String::strip)
                .distinct()
                .toList();
    }

    /** True when no filter at all was supplied — the one combination that must never be sent. */
    public boolean isEmpty() {
        return jobTitles.isEmpty()
                && seniorities.isEmpty()
                && departments.isEmpty()
                && industries.isEmpty()
                && companyNames.isEmpty()
                && companyDomains.isEmpty()
                && countries.isEmpty()
                && companySizes.isEmpty()
                && requiredDataPoints.isEmpty();
    }

    /** True when at least one company-level filter was supplied. */
    public boolean hasCompanyCriteria() {
        return !industries.isEmpty()
                || !companyNames.isEmpty()
                || !companyDomains.isEmpty()
                || !companySizes.isEmpty()
                || !excludedCompanyDomains.isEmpty();
    }

    /** True when at least one contact-level filter was supplied. */
    public boolean hasContactCriteria() {
        return !jobTitles.isEmpty()
                || !seniorities.isEmpty()
                || !departments.isEmpty()
                || !countries.isEmpty()
                || !requiredDataPoints.isEmpty();
    }

    /** Human-readable summary for the export's audit sheet and for the log. */
    public String describe() {
        StringBuilder sb = new StringBuilder();
        appendIfPresent(sb, "jobTitles", jobTitles);
        appendIfPresent(sb, "seniorities", seniorities);
        appendIfPresent(sb, "departments", departments);
        appendIfPresent(sb, "industries", industries);
        appendIfPresent(sb, "companyNames", companyNames);
        appendIfPresent(sb, "companyDomains", companyDomains);
        appendIfPresent(sb, "countries", countries);
        appendIfPresent(sb, "requiredDataPoints", requiredDataPoints);
        if (!companySizes.isEmpty()) {
            sb.append("companySizes=").append(companySizes).append("; ");
        }
        return sb.length() == 0 ? "none" : sb.toString().strip();
    }

    private void appendIfPresent(StringBuilder sb, String name, List<String> values) {
        if (!values.isEmpty()) {
            sb.append(name).append('=').append(String.join("|", values)).append("; ");
        }
    }
}
