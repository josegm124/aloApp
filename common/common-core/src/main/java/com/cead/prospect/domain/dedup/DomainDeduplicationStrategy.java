package com.cead.prospect.domain.dedup;

import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Collapses records sharing a web/email domain.
 *
 * <p>Stricter and more reliable than company-name matching when the data carries domains, since a
 * domain is already canonical. {@code www.} and a trailing dot are stripped so that
 * {@code www.acme.com} and {@code acme.com} match.
 */
@Component
public class DomainDeduplicationStrategy implements DeduplicationStrategy<DeduplicableRecord> {

    @Override
    public DeduplicationField field() {
        return DeduplicationField.DOMAIN;
    }

    @Override
    public String keyOf(DeduplicableRecord record) {
        String domain = record.domain();
        if (domain == null || domain.isBlank()) {
            return null;
        }
        String cleaned = domain.strip().toLowerCase(Locale.ROOT);
        // Tolerate a full URL where a bare domain was expected.
        cleaned = cleaned.replaceFirst("^https?://", "");
        cleaned = cleaned.replaceFirst("^www\\.", "");
        int slash = cleaned.indexOf('/');
        if (slash >= 0) {
            cleaned = cleaned.substring(0, slash);
        }
        cleaned = cleaned.replaceAll("\\.$", "");
        return cleaned.isEmpty() ? null : cleaned;
    }
}
