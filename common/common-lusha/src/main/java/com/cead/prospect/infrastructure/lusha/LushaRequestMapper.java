package com.cead.prospect.infrastructure.lusha;

import com.cead.prospect.domain.model.lusha.CompanySizeRange;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.infrastructure.lusha.dto.LushaDtos;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Translates this application's filter vocabulary into a Lusha prospecting request.
 *
 * <p>Where the translation is not one-to-one, and why:
 *
 * <ul>
 *   <li><b>Industry is a company filter.</b> A caller naturally says "find me CISOs in
 *       cybersecurity", but Lusha models industry on the company, not the contact. Sending it as a
 *       contact filter would be rejected or silently ignored.
 *   <li><b>Seniority is numeric.</b> Lusha takes {@code seniorityIds}, so names are resolved to ids
 *       upstream (against Lusha's own free filter-discovery endpoint) and arrive here already
 *       converted.
 *   <li><b>Absent means absent.</b> An empty list produces {@code null}, not {@code []}. An empty
 *       array is a filter that matches nothing, which would either return zero rows or, worse,
 *       change the result set we are billed for.
 * </ul>
 */
@Component
public class LushaRequestMapper {

    public LushaDtos.ProspectingRequest toProspectingRequest(
            ProspectSearchCriteria criteria, List<Integer> seniorityIds, int page, int pageSize) {

        LushaDtos.ContactCriteria contactInclude =
                nullIfEmpty(
                        new LushaDtos.ContactCriteria(
                                orNull(criteria.jobTitles()),
                                orNull(criteria.departments()),
                                seniorityIds == null || seniorityIds.isEmpty() ? null : seniorityIds,
                                orNull(criteria.countries()),
                                orNull(criteria.requiredDataPoints())));

        LushaDtos.CompanyCriteria companyInclude =
                nullIfEmpty(
                        new LushaDtos.CompanyCriteria(
                                orNull(criteria.companyNames()),
                                orNull(criteria.companyDomains()),
                                orNull(criteria.industries()),
                                criteria.companySizes().isEmpty()
                                        ? null
                                        : criteria.companySizes().stream()
                                                .map(this::toRange)
                                                .toList()));

        LushaDtos.CompanyCriteria companyExclude =
                criteria.excludedCompanyDomains().isEmpty()
                        ? null
                        : new LushaDtos.CompanyCriteria(
                                null, criteria.excludedCompanyDomains(), null, null);

        LushaDtos.ContactFilters contactFilters =
                contactInclude == null ? null : new LushaDtos.ContactFilters(contactInclude, null);

        LushaDtos.CompanyFilters companyFilters =
                (companyInclude == null && companyExclude == null)
                        ? null
                        : new LushaDtos.CompanyFilters(companyInclude, companyExclude);

        LushaDtos.Options options =
                criteria.maxContactsPerCompany() == null
                        ? null
                        : new LushaDtos.Options(null, criteria.maxContactsPerCompany());

        return new LushaDtos.ProspectingRequest(
                new LushaDtos.Pagination(page, pageSize),
                new LushaDtos.Filters(contactFilters, companyFilters),
                options);
    }

    private LushaDtos.Range toRange(CompanySizeRange range) {
        return new LushaDtos.Range(range.min(), range.max());
    }

    private List<String> orNull(List<String> values) {
        return values == null || values.isEmpty() ? null : values;
    }

    private LushaDtos.ContactCriteria nullIfEmpty(LushaDtos.ContactCriteria criteria) {
        boolean empty =
                criteria.jobTitles() == null
                        && criteria.departments() == null
                        && criteria.seniorityIds() == null
                        && criteria.countries() == null
                        && criteria.existingDataPoints() == null;
        return empty ? null : criteria;
    }

    private LushaDtos.CompanyCriteria nullIfEmpty(LushaDtos.CompanyCriteria criteria) {
        boolean empty =
                criteria.names() == null
                        && criteria.domains() == null
                        && criteria.industriesLabels() == null
                        && criteria.sizes() == null;
        return empty ? null : criteria;
    }
}
