package com.cead.prospect.domain.dedup;

import org.springframework.stereotype.Component;

/**
 * Collapses records sharing a phone number.
 *
 * <p>All formatting is stripped so {@code +52 (55) 1234-5678} and {@code 525512345678} match.
 * Numbers shorter than seven digits are treated as unusable (extensions, partial data) and yield a
 * {@code null} key, which keeps the record rather than merging unrelated people.
 */
@Component
public class PhoneDeduplicationStrategy implements DeduplicationStrategy<DeduplicableRecord> {

    private static final int MIN_SIGNIFICANT_DIGITS = 7;

    @Override
    public DeduplicationField field() {
        return DeduplicationField.PHONE;
    }

    @Override
    public String keyOf(DeduplicableRecord record) {
        String phone = record.phone();
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String digits = phone.replaceAll("\\D", "");
        return digits.length() < MIN_SIGNIFICANT_DIGITS ? null : digits;
    }
}
