package com.cead.prospect.domain.model.mailchimp;

/**
 * What happened to one contact during an import.
 *
 * <p>An import is expected to partially fail — an invalid address here, a previously unsubscribed
 * contact there — so every contact gets an individual outcome instead of the whole batch failing.
 * These rows become the audit sheet of the export.
 */
public record MemberUpsertOutcome(String email, ImportStatus status, String detail) {

    public enum ImportStatus {
        /** The contact was not present and was added. */
        CREATED,
        /** The contact already existed and its fields were refreshed. */
        UPDATED,
        /** Rejected locally before contacting Mailchimp (e.g. malformed address). */
        SKIPPED_INVALID,
        /** Mailchimp refused this contact. {@code detail} carries the sanitised reason. */
        FAILED
    }

    public boolean succeeded() {
        return status == ImportStatus.CREATED || status == ImportStatus.UPDATED;
    }
}
