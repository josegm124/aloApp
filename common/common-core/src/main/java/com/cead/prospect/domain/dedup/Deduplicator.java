package com.cead.prospect.domain.dedup;

import com.cead.prospect.exception.ValidationException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The one deduplication algorithm, parameterised by a {@link DeduplicationStrategy}.
 *
 * <p>This is the pay-off of the Strategy pattern: the loop below never changes. Supporting a new
 * key means adding an enum constant and one strategy bean — no edit here, none in the exporters,
 * none in the workflow.
 *
 * <p>Two behaviours are contractual and tested:
 *
 * <ul>
 *   <li><b>First occurrence wins.</b> Input order is preserved, so an export deduplicated by email
 *       keeps the first (typically most recent) record and drops later ones.
 *   <li><b>A record with no key is never dropped.</b> Deduplicating by company must not silently
 *       discard every contact whose company is unknown — that would lose data the caller asked to
 *       export.
 * </ul>
 */
@Component
public class Deduplicator {

    private final Map<DeduplicationField, DeduplicationStrategy<DeduplicableRecord>> strategies;

    public Deduplicator(List<DeduplicationStrategy<DeduplicableRecord>> availableStrategies) {
        Map<DeduplicationField, DeduplicationStrategy<DeduplicableRecord>> byField =
                new LinkedHashMap<>();
        for (DeduplicationStrategy<DeduplicableRecord> strategy : availableStrategies) {
            byField.put(strategy.field(), strategy);
        }
        this.strategies = Map.copyOf(byField);
    }

    /** The fields that actually have an implementation registered. */
    public Set<DeduplicationField> supportedFields() {
        Set<DeduplicationField> fields = new HashSet<>(strategies.keySet());
        fields.add(DeduplicationField.NONE);
        return fields;
    }

    /**
     * Removes duplicates according to {@code field}.
     *
     * @throws ValidationException if the field has no registered strategy — better to refuse than
     *     to silently export un-deduplicated data the caller believes was deduplicated
     */
    public <T extends DeduplicableRecord> DeduplicationResult<T> deduplicate(
            List<T> records, DeduplicationField field) {

        if (field == null || field == DeduplicationField.NONE) {
            return DeduplicationResult.notApplied(records);
        }

        DeduplicationStrategy<DeduplicableRecord> strategy = strategies.get(field);
        if (strategy == null) {
            throw new ValidationException(
                    "Deduplication by %s is not supported. Supported values: %s."
                            .formatted(field, supportedFields()),
                    "no DeduplicationStrategy bean registered for " + field);
        }

        Set<String> seen = new HashSet<>();
        List<T> kept = new ArrayList<>(records.size());
        int withoutKey = 0;

        for (T record : records) {
            String key = strategy.keyOf(record);
            if (key == null) {
                // Not comparable on this field: keep it rather than lose it.
                withoutKey++;
                kept.add(record);
                continue;
            }
            if (seen.add(key)) {
                kept.add(record);
            }
        }

        return new DeduplicationResult<>(kept, records.size(), records.size() - kept.size(), withoutKey);
    }
}
