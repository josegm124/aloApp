package com.cead.prospect.domain.dedup;

import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Collapses records that belong to the same company — one contact per company.
 *
 * <p>Company names arrive inconsistently ("Acme, Inc.", "ACME Inc", "Acme"), so the key is
 * normalised: lower-cased, punctuation removed, and a trailing legal-form suffix dropped. Without
 * that step this strategy would barely remove anything, which is the usual reason company-level
 * deduplication disappoints.
 */
@Component
public class CompanyDeduplicationStrategy implements DeduplicationStrategy<DeduplicableRecord> {

    private static final Set<String> LEGAL_SUFFIXES =
            Set.of(
                    "inc", "incorporated", "llc", "ltd", "limited", "corp", "corporation", "co",
                    "company", "gmbh", "sa", "sas", "sl", "srl", "bv", "nv", "ag", "plc", "pty",
                    "sab", "sapi", "cv", "sadecv");

    @Override
    public DeduplicationField field() {
        return DeduplicationField.COMPANY;
    }

    @Override
    public String keyOf(DeduplicableRecord record) {
        String company = record.company();
        if (company == null || company.isBlank()) {
            return null;
        }

        String normalised =
                company.strip()
                        .toLowerCase(Locale.ROOT)
                        .replaceAll("[.,]", " ")
                        .replaceAll("[^\\p{L}\\p{N}& ]", " ")
                        .replaceAll("\\s+", " ")
                        .strip();

        // Drop trailing legal forms: "acme inc" and "acme" are the same account.
        String[] tokens = normalised.split(" ");
        int end = tokens.length;
        while (end > 1 && LEGAL_SUFFIXES.contains(tokens[end - 1])) {
            end--;
        }
        String result = String.join(" ", java.util.Arrays.copyOfRange(tokens, 0, end)).strip();
        return result.isEmpty() ? null : result;
    }
}
