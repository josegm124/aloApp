package com.cead.prospect.domain.dedup;

/**
 * A record that can be deduplicated.
 *
 * <p>Implemented by every exportable row type. Keeping the deduplication keys behind one small
 * interface is what lets a strategy work across Mailchimp recipients and Lusha prospects alike, and
 * what lets a new strategy be added without touching either model.
 *
 * <p>Any accessor may return {@code null} when the underlying source does not carry that datum.
 * Records whose key is absent are never silently dropped — see {@link Deduplicator}.
 */
public interface DeduplicableRecord {

    /** Primary email address, or {@code null}. */
    String email();

    /** Company name, or {@code null} when the source does not provide one. */
    String company();

    /** Company web/email domain, or {@code null}. */
    String domain();

    /** Primary phone number, or {@code null}. */
    String phone();
}
