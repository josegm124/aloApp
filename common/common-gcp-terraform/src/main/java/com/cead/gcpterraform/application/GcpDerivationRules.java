package com.cead.gcpterraform.application;

import static java.util.Map.entry;

import java.util.Map;
import java.util.function.Function;

/**
 * The documented, deterministic derivation rule for every {@code DERIVABLE} requirement in the
 * catalog - the spec's own explicit requirement: "la regla de derivación debe estar implementada/
 * documentada, no improvisada por el LLM." Adding a new DERIVABLE field means adding one entry
 * here, never leaving the LLM to guess.
 *
 * <p>{@code Map.ofEntries} (not {@code Map.of}) since this now exceeds {@code Map.of}'s 10-pair
 * overload ceiling - purely a mechanical switch, same immutable-map semantics.
 */
final class GcpDerivationRules {

    private GcpDerivationRules() {}

    static final Map<String, Function<Map<String, Object>, Object>> RULES =
            Map.ofEntries(
                    // Regional dynamic routing is the safer, more common V1 default.
                    entry("network.routing_mode", values -> "REGIONAL"),
                    // A subnet's own region, absent an explicit override, is the deployment's common region.
                    entry("network.subnet_region", values -> values.get("common.region")),
                    // A bucket's own location, absent an explicit override, is the deployment's common region.
                    entry("storage.location", values -> values.get("common.region")),
                    // STANDARD is the default storage class unless a cost/access-pattern reason overrides it.
                    entry("storage.storage_class", values -> "STANDARD"),
                    // V1 simplification: the first zone in the common region ("-a" suffix) - documented, not guessed.
                    entry(
                            "compute.zone",
                            values -> {
                                Object region = values.get("common.region");
                                return region == null ? null : region + "-a";
                            }),
                    // A publicly reserved static IP is the common V1 case unless the user asks for INTERNAL.
                    entry("network.static_ip_address_type", values -> "EXTERNAL"),
                    // Regional static IPs are derived directly from the already-confirmed common.region.
                    entry("network.static_ip_region", values -> values.get("common.region")),
                    // A public-facing Network Load Balancer is the common V1 case unless the user asks for INTERNAL.
                    entry("network.lb_scheme", values -> "EXTERNAL"),
                    // This is a regional (not global) load balancer, derived from the already-confirmed common.region.
                    entry("network.lb_region", values -> values.get("common.region")),
                    // The DNS zone's own Terraform resource name, absent an explicit override, follows the
                    // deployment's naming_prefix convention.
                    entry(
                            "dns.zone_name",
                            values -> {
                                Object prefix = values.get("common.naming_prefix");
                                return prefix == null ? null : prefix + "-zone";
                            }),
                    // A publicly resolvable DNS zone is the common V1 case unless the user asks for a private zone.
                    entry("dns.zone_visibility", values -> "public"),
                    // OR is the simplest, most common way to combine multiple alert conditions.
                    entry("monitoring.alert_policy_combiner", values -> "OR"));

    /** Null if the rule doesn't exist for this id, or if its own dependency isn't confirmed yet either. */
    static Object derive(String requirementId, Map<String, Object> confirmedValues) {
        Function<Map<String, Object>, Object> rule = RULES.get(requirementId);
        return rule == null ? null : rule.apply(confirmedValues);
    }
}
