package com.cead.gcpterraform.application;

import java.util.List;
import java.util.Map;

/**
 * @param terraformFiles filename -> file content, exactly as the LLM generated them - never persisted by this use case.
 * @param matchedServices the catalog service ids this Terraform is meant to cover - re-validated against the catalog, never trusted at face value.
 * @param confirmedValues the same confirmed values the completeness check used - re-derived independently here, never a trusted "checklistPassed" boolean from the LLM.
 */
public record ValidateTerraformCommand(Map<String, String> terraformFiles, List<String> matchedServices, Map<String, Object> confirmedValues) {

    public ValidateTerraformCommand {
        terraformFiles = terraformFiles == null ? Map.of() : Map.copyOf(terraformFiles);
        matchedServices = matchedServices == null ? List.of() : List.copyOf(matchedServices);
        confirmedValues = confirmedValues == null ? Map.of() : Map.copyOf(confirmedValues);
    }
}
