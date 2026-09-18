package com.cead.gcpterraform.application;

import java.util.List;
import java.util.Map;

/**
 * @param intentSummary free-text summary the LLM captured from the user - informational only, never parsed for values.
 * @param detectedServices catalog service ids (e.g. "storage.bucket") the LLM believes are involved - each is checked against the catalog, never trusted as automatically supported.
 * @param confirmedValues requirement id -> value, only for values the user has explicitly confirmed - never guessed or defaulted by this use case.
 */
public record ValidateInfrastructureRequestCommand(String intentSummary, List<String> detectedServices, Map<String, Object> confirmedValues) {

    public ValidateInfrastructureRequestCommand {
        detectedServices = detectedServices == null ? List.of() : List.copyOf(detectedServices);
        confirmedValues = confirmedValues == null ? Map.of() : Map.copyOf(confirmedValues);
    }
}
