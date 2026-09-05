package com.cead.prospect.domain.dedup;

import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Collapses records that share an email address.
 *
 * <p>Comparison is case-insensitive and whitespace-trimmed because mailing lists routinely contain
 * the same person as {@code Jane@Acme.com} and {@code jane@acme.com  }.
 *
 * <p>Deliberately does <em>not</em> strip Gmail-style dots or {@code +tag} suffixes: those are only
 * equivalent on some providers, and wrongly merging two real people is worse than keeping a
 * duplicate.
 */
@Component
public class EmailDeduplicationStrategy implements DeduplicationStrategy<DeduplicableRecord> {

    @Override
    public DeduplicationField field() {
        return DeduplicationField.EMAIL;
    }

    @Override
    public String keyOf(DeduplicableRecord record) {
        String email = record.email();
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
