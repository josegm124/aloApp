package com.cead.gcpterraform.application;

import com.cead.gcpterraform.domain.GcpServiceCatalog;
import com.cead.gcpterraform.domain.GcpServiceDefinition;
import com.cead.gcpterraform.domain.RequirementClassification;
import com.cead.gcpterraform.domain.RequirementField;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The backend authority on completeness (the spec's own "principio central": the backend decides
 * completeness/validity, never the LLM). Pure catalog lookups + set arithmetic against the
 * caller-confirmed values - no inference, no silent defaults for REQUIRED/RECOMMENDED fields, only
 * the documented {@link GcpDerivationRules} for DERIVABLE ones.
 *
 * <p>"Open" for a RECOMMENDED field means: no key for it exists at all in {@code confirmedValues}
 * yet - once the LLM has asked and gotten either a real value OR an explicit decision to skip, the
 * caller is expected to pass a key for it either way. This convention is documented in this
 * module's README - there is no separate "explicitly declined" sentinel in V1.
 */
@Service
public class ValidateGcpInfrastructureRequestUseCase {

    private final GcpServiceCatalog catalog;

    public ValidateGcpInfrastructureRequestUseCase(GcpServiceCatalog catalog) {
        this.catalog = catalog;
    }

    public InfrastructureValidationResult execute(ValidateInfrastructureRequestCommand command) {
        List<String> matched = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();
        for (String serviceId : command.detectedServices()) {
            if (catalog.isSupported(serviceId)) {
                matched.add(serviceId);
            } else {
                unsupported.add(serviceId);
            }
        }

        if (command.detectedServices().isEmpty()) {
            return new InfrastructureValidationResult(
                    ValidationStatus.INCOMPLETE,
                    catalog.catalogVersion(),
                    List.of(),
                    requiredOnly(catalog.commonRequirements(), command.confirmedValues()),
                    List.of(),
                    Map.of(),
                    List.of(),
                    NextAction.ASK_USER);
        }

        if (matched.isEmpty()) {
            return new InfrastructureValidationResult(
                    ValidationStatus.UNSUPPORTED_SERVICE,
                    catalog.catalogVersion(),
                    List.of(),
                    List.of(),
                    List.of(),
                    Map.of(),
                    unsupported,
                    NextAction.CONTINUE_WITHOUT_MCP_SUPPORT);
        }

        // Common checklist always applies; service-specific checklists only for matched services -
        // deduplicated by id, since two services could theoretically share a common-style field.
        Set<String> seenIds = new LinkedHashSet<>();
        List<RequirementField> applicableFields = new ArrayList<>();
        for (RequirementField field : catalog.commonRequirements()) {
            if (seenIds.add(field.id())) {
                applicableFields.add(field);
            }
        }
        for (String serviceId : matched) {
            GcpServiceDefinition service = catalog.findService(serviceId).orElseThrow();
            for (RequirementField field : service.requirements()) {
                if (seenIds.add(field.id())) {
                    applicableFields.add(field);
                }
            }
        }

        List<RequirementField> missingRequired = new ArrayList<>();
        List<RequirementField> openRecommended = new ArrayList<>();
        Map<String, Object> derived = new LinkedHashMap<>();

        for (RequirementField field : applicableFields) {
            boolean confirmed = command.confirmedValues().containsKey(field.id());
            switch (field.classification()) {
                case REQUIRED -> {
                    if (!confirmed) {
                        missingRequired.add(field);
                    }
                }
                case RECOMMENDED -> {
                    if (!confirmed) {
                        openRecommended.add(field);
                    }
                }
                case DERIVABLE -> {
                    if (!confirmed) {
                        Object value = GcpDerivationRules.derive(field.id(), command.confirmedValues());
                        if (value != null) {
                            derived.put(field.id(), value);
                        }
                    }
                }
                default -> throw new IllegalStateException("Unknown classification: " + field.classification());
            }
        }

        ValidationStatus status;
        NextAction nextAction;
        if (!missingRequired.isEmpty()) {
            status = ValidationStatus.INCOMPLETE;
            nextAction = NextAction.ASK_USER;
        } else if (!openRecommended.isEmpty()) {
            status = ValidationStatus.READY;
            nextAction = NextAction.CONFIRM_RECOMMENDED;
        } else {
            status = ValidationStatus.READY;
            nextAction = NextAction.GENERATE_TERRAFORM;
        }

        return new InfrastructureValidationResult(status, catalog.catalogVersion(), matched, missingRequired, openRecommended, derived, unsupported, nextAction);
    }

    private static List<RequirementField> requiredOnly(List<RequirementField> fields, Map<String, Object> confirmedValues) {
        List<RequirementField> result = new ArrayList<>();
        for (RequirementField field : fields) {
            if (field.classification() == RequirementClassification.REQUIRED && !confirmedValues.containsKey(field.id())) {
                result.add(field);
            }
        }
        return result;
    }
}
