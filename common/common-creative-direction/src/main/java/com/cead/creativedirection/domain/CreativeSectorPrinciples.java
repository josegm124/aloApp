package com.cead.creativedirection.domain;

import java.util.List;

/**
 * One sector's catalog entry - abstract, general design principles only (paletas, jerarquía,
 * contraste, tono, etc., per the product spec's own list), never a specific brand's visual
 * identity. Loaded from {@code creative-sectors-catalog.json} via Jackson record deserialization.
 */
public record CreativeSectorPrinciples(
        Sector sector,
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
        List<String> contrast,
        List<String> hardRules,
        List<String> softRecommendations) {}
