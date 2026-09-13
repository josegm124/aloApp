package com.cead.prospect.lambda;

import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;
import java.util.Locale;

/**
 * Strict parsing for {@code requestedFields}: an unrecognized value is a validation error, never
 * silently dropped - dropping it would understate an estimate the caller is about to approve.
 */
final class LushaRevealFields {

    private LushaRevealFields() {}

    static List<RevealField> parseRequired(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        return raw.stream().map(LushaRevealFields::parseStrict).toList();
    }

    private static RevealField parseStrict(String raw) {
        try {
            return RevealField.valueOf(raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new MalformedRequestException(e);
        }
    }
}
