package com.cead.gcpterraform.application;

import java.util.Map;
import java.util.function.Function;

/**
 * The documented, deterministic derivation rule for every {@code DERIVABLE} requirement in the
 * catalog - the spec's own explicit requirement: "la regla de derivación debe estar implementada/
 * documentada, no improvisada por el LLM." Adding a new DERIVABLE field means adding one entry
 * here, never leaving the LLM to guess.
 */
final class GcpDerivationRules {

    private GcpDerivationRules() {}

    static final Map<String, Function<Map<String, Object>, Object>> RULES =
            Map.of(
                    // Regional dynamic routing is the safer, more common V1 default.
                    "network.routing_mode", values -> "REGIONAL",
                    // A subnet's own region, absent an explicit override, is the deployment's common region.
                    "network.subnet_region", values -> values.get("common.region"),
                    // A bucket's own location, absent an explicit override, is the deployment's common region.
                    "storage.location", values -> values.get("common.region"),
                    // STANDARD is the default storage class unless a cost/access-pattern reason overrides it.
                    "storage.storage_class", values -> "STANDARD",
                    // V1 simplification: the first zone in the common region ("-a" suffix) - documented, not guessed.
                    "compute.zone",
                    values -> {
                        Object region = values.get("common.region");
                        return region == null ? null : region + "-a";
                    });

    /** Null if the rule doesn't exist for this id, or if its own dependency isn't confirmed yet either. */
    static Object derive(String requirementId, Map<String, Object> confirmedValues) {
        Function<Map<String, Object>, Object> rule = RULES.get(requirementId);
        return rule == null ? null : rule.apply(confirmedValues);
    }
}
