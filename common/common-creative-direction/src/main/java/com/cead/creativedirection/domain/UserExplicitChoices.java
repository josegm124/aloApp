package com.cead.creativedirection.domain;

import java.util.List;
import java.util.Map;

/**
 * Whatever the user explicitly decided - echoed back verbatim as {@code userChoicesToPreserve} in
 * the response, never reinterpreted or validated against the catalog. Hard rule (product spec):
 * an explicit user choice always wins over anything in {@code recommendedFramework} for the same
 * concern - this type exists so that priority is unambiguous to the calling LLM, not something it
 * has to infer from prose.
 */
public record UserExplicitChoices(List<String> colors, List<String> fonts, String style, Map<String, Object> other) {

    public UserExplicitChoices {
        colors = colors == null ? List.of() : List.copyOf(colors);
        fonts = fonts == null ? List.of() : List.copyOf(fonts);
        other = other == null ? Map.of() : Map.copyOf(other);
    }

    public static UserExplicitChoices empty() {
        return new UserExplicitChoices(List.of(), List.of(), null, Map.of());
    }
}
