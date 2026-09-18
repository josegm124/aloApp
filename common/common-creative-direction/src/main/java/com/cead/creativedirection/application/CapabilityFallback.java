package com.cead.creativedirection.application;

/**
 * What the calling LLM must do if it does not actually have {@code requiredCapability} available -
 * structured for the LLM to reinterpret, never prose for the end user (product spec §"Respuestas
 * exitosas"). Closes a gap found on review: {@code requiredCapability} alone told the LLM WHAT it
 * needs, but nothing told it WHAT TO DO if that capability is missing - this field is that missing
 * instruction. The backend still never inspects or detects the caller's actual tool availability
 * (that stays entirely client-side, per the architecture's own explicit constraint) - this is a
 * fixed, always-the-same instruction for the "unavailable" case, not a live capability check.
 *
 * @param whenUnavailable what the LLM must do - always {@code INFORM_USER_AND_STOP_GENERATION} in
 *     V1: tell the user a suitable tool/capability is needed and stop, never silently continuing.
 * @param allowFakeGeneration always {@code false} - the LLM must never claim to have generated an
 *     image it didn't actually generate.
 * @param allowTextOnlySubstituteAsFinalAsset always {@code false} - a text description is not an
 *     acceptable substitute final deliverable for a visual asset; producing one is not "helping."
 */
public record CapabilityFallback(String whenUnavailable, boolean allowFakeGeneration, boolean allowTextOnlySubstituteAsFinalAsset) {

    static final CapabilityFallback STANDARD = new CapabilityFallback("INFORM_USER_AND_STOP_GENERATION", false, false);
}
