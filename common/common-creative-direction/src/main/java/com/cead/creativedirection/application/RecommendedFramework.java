package com.cead.creativedirection.application;

import java.util.List;

/**
 * The sector+channel+assetType catalog framework, always fully populated regardless of what the
 * user already specified - the LLM composes this together with {@code userChoicesToPreserve} on
 * the response, giving priority to the user's explicit choices for the same concern (hard rule:
 * user's explicit choice always wins - see {@code GetCreativeFrameworkUseCase}'s javadoc).
 */
public record RecommendedFramework(
        List<String> primaryPalette,
        List<String> secondaryPalette,
        List<String> accentOptions,
        List<String> typographyDirections,
        List<String> composition,
        String visualDensity,
        List<String> backgroundTreatment,
        List<String> imageDirection,
        List<String> tone,
        List<String> spacing,
        List<String> contrast) {}
