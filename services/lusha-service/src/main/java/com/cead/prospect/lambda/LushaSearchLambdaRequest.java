package com.cead.prospect.lambda;

import com.cead.prospect.application.lusha.saas.SearchContactsCommand;
import com.cead.prospect.domain.model.lusha.CompanySizeRange;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import java.util.List;

/** Mirrors {@link ProspectSearchCriteria} 1:1 plus pagination - pure structural mapping. */
public record LushaSearchLambdaRequest(
        List<String> jobTitles,
        List<String> seniorities,
        List<String> departments,
        List<String> industries,
        List<String> companyNames,
        List<String> companyDomains,
        List<String> countries,
        List<CompanySizeRangeRequest> companySizes,
        List<String> requiredDataPoints,
        List<String> excludedCompanyDomains,
        Integer maxContactsPerCompany,
        Integer page,
        Integer pageSize) {

    public record CompanySizeRangeRequest(Integer min, Integer max) {}

    public SearchContactsCommand toCommand() {
        List<CompanySizeRange> sizes =
                companySizes == null
                        ? List.of()
                        : companySizes.stream().map(s -> new CompanySizeRange(s.min(), s.max())).toList();
        ProspectSearchCriteria criteria =
                new ProspectSearchCriteria(
                        jobTitles, seniorities, departments, industries, companyNames, companyDomains, countries,
                        sizes, requiredDataPoints, excludedCompanyDomains, maxContactsPerCompany);
        return new SearchContactsCommand(criteria, page == null ? 0 : page, pageSize == null ? 25 : pageSize);
    }
}
