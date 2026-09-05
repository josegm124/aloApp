package com.cead.prospect.api.mapper;

import com.cead.prospect.api.dto.lusha.LushaExportResponse;
import com.cead.prospect.api.dto.lusha.LushaProspectSearchRequest;
import com.cead.prospect.api.dto.lusha.ProspectDto;
import com.cead.prospect.application.lusha.LushaExportCommand;
import com.cead.prospect.application.lusha.LushaExportResult;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import org.springframework.stereotype.Component;

/** Converts between the public Lusha contract and the application's own types. */
@Component
public class LushaApiMapper {

    private final FileResponseMapper fileMapper;

    public LushaApiMapper(FileResponseMapper fileMapper) {
        this.fileMapper = fileMapper;
    }

    public LushaExportCommand toCommand(LushaProspectSearchRequest request) {
        return new LushaExportCommand(
                toCriteria(request),
                request.reveal(),
                request.deduplicateBy(),
                request.maxResults(),
                request.maxRevealCredits());
    }

    public ProspectSearchCriteria toCriteria(LushaProspectSearchRequest request) {
        return new ProspectSearchCriteria(
                request.jobTitles(),
                request.seniorities(),
                request.departments(),
                request.industries(),
                request.companyNames(),
                request.companyDomains(),
                request.countries(),
                request.companySizes(),
                request.requiredDataPoints(),
                request.excludedCompanyDomains(),
                request.maxContactsPerCompany());
    }

    public LushaExportResponse toResponse(LushaExportResult result) {
        return new LushaExportResponse(
                result.executionId().value(),
                result.status(),
                fileMapper.toFileResponse(result.file()),
                result.prospectsFound(),
                result.prospectsExported(),
                result.duplicatesRemoved(),
                result.prospectsEnriched(),
                result.searchCreditsCharged(),
                result.revealCreditsCharged(),
                result.totalCreditsCharged(),
                result.estimatedRevealCredits(),
                result.durationMs(),
                result.prospects().stream()
                        .limit(LushaExportResponse.SAMPLE_LIMIT)
                        .map(this::toDto)
                        .toList());
    }

    public ProspectDto toDto(Prospect prospect) {
        return new ProspectDto(
                prospect.lushaContactId(),
                prospect.firstName(),
                prospect.lastName(),
                prospect.jobTitle(),
                prospect.seniority(),
                prospect.departments(),
                prospect.companyName(),
                prospect.companyDomain(),
                prospect.companyIndustry(),
                prospect.country(),
                prospect.city(),
                prospect.linkedinUrl(),
                prospect.email(),
                prospect.phone(),
                prospect.revealed(),
                prospect.availableDataPoints(),
                prospect.estimatedRevealCredits(),
                prospect.errorCode());
    }
}
