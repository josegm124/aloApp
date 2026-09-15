package com.cead.prospect.lambda;

import com.cead.prospect.application.lusha.LushaExportCommand;
import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.model.lusha.CompanySizeRange;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;

/**
 * Mirrors {@link LushaExportCommand} 1:1, criteria fields structured exactly like {@link
 * LushaSearchLambdaRequest} - pure structural mapping, no business logic.
 */
public record LushaExportLambdaRequest(
        List<String> jobTitles,
        List<String> seniorities,
        List<String> departments,
        List<String> industries,
        List<String> companyNames,
        List<String> companyDomains,
        List<String> countries,
        List<LushaSearchLambdaRequest.CompanySizeRangeRequest> companySizes,
        List<String> requiredDataPoints,
        List<String> excludedCompanyDomains,
        Integer maxContactsPerCompany,
        List<RevealField> reveal,
        DeduplicationField deduplicateBy,
        Integer maxResults,
        Integer maxRevealCredits) {

    public LushaExportCommand toCommand() {
        List<CompanySizeRange> sizes =
                companySizes == null
                        ? List.of()
                        : companySizes.stream().map(s -> new CompanySizeRange(s.min(), s.max())).toList();
        ProspectSearchCriteria criteria =
                new ProspectSearchCriteria(
                        jobTitles, seniorities, departments, industries, companyNames, companyDomains, countries,
                        sizes, requiredDataPoints, excludedCompanyDomains, maxContactsPerCompany);
        return new LushaExportCommand(criteria, reveal, deduplicateBy, maxResults, maxRevealCredits);
    }
}
