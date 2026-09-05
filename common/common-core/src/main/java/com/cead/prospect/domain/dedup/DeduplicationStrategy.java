package com.cead.prospect.domain.dedup;

/**
 * Extracts the comparison key for one deduplication field.
 *
 * <p>The Strategy pattern is used here for a concrete reason: the alternative — an
 * {@code if (email) … else if (company) …} chain — would have to be repeated in every export path
 * and in the workflow, and each new key would mean editing all of them. With this interface the
 * general algorithm in {@link Deduplicator} never changes.
 *
 * <p>Implementations must be stateless and must normalise the key (trim, case-fold, strip
 * formatting) so that "Acme Corp " and "acme corp" collapse together.
 *
 * @param <T> the record type; normally {@link DeduplicableRecord}
 */
public interface DeduplicationStrategy<T> {

    /** The field this strategy implements. Used to select it at runtime. */
    DeduplicationField field();

    /**
     * Returns the normalised comparison key, or {@code null} when this record carries no value for
     * the field. A {@code null} key means "cannot be compared" and the record is kept as-is.
     */
    String keyOf(T record);
}
