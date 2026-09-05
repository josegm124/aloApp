package com.cead.prospect.domain.dedup;

import java.util.List;

/**
 * Outcome of a deduplication pass.
 *
 * <p>{@code recordsWithoutKey} is reported separately from {@code removed} because the two mean
 * very different things to whoever reads the export: "12 duplicates collapsed" is a result, while
 * "40 rows had no company and were all kept" is a data-quality warning about the chosen field.
 *
 * @param <T> record type
 */
public record DeduplicationResult<T>(
        List<T> records, int inputCount, int removed, int recordsWithoutKey) {

    public DeduplicationResult {
        records = List.copyOf(records);
    }

    public static <T> DeduplicationResult<T> notApplied(List<T> records) {
        return new DeduplicationResult<>(records, records.size(), 0, 0);
    }
}
