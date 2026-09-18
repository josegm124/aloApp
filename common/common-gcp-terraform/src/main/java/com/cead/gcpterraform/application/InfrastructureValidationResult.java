package com.cead.gcpterraform.application;

import com.cead.gcpterraform.domain.RequirementField;
import java.util.List;
import java.util.Map;

public record InfrastructureValidationResult(
        ValidationStatus status,
        String catalogVersion,
        List<String> matchedServices,
        List<RequirementField> missingRequired,
        List<RequirementField> openRecommended,
        Map<String, Object> derived,
        List<String> unsupportedServices,
        NextAction nextAction) {}
