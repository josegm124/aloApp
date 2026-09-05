package com.cead.prospect.domain.model.mailchimp;

/**
 * A member's profile within one Mailchimp audience, from {@code GET /lists/{list_id}/members}.
 *
 * <p>{@code firstName}/{@code lastName}/{@code phone} read Mailchimp's own standard merge tags
 * ({@code FNAME}/{@code LNAME}/{@code PHONE}), present by default on virtually every audience.
 *
 * <p>{@code jobTitle} and {@code industry} read whichever custom {@code MMERGEn} tag actually means
 * job title/industry <em>for this specific audience</em> — see {@link
 * com.cead.prospect.infrastructure.mailchimp.MailchimpAudienceMergeFields}. Mailchimp numbers custom
 * fields independently per audience, so the same tag number means a different field (or nothing) in
 * a different list; that class is the single place the per-audience mapping is verified and kept.
 * For an audience with no verified mapping, both cells are simply blank — never wrong data.
 */
public record MailchimpMemberProfile(
        String email, String firstName, String lastName, String phone, String jobTitle, String industry) {

    /** {@code "First Last"}, trimmed, or {@code null} when Mailchimp has neither name field. */
    public String fullName() {
        String joined = ((firstName == null ? "" : firstName) + " " + (lastName == null ? "" : lastName)).strip();
        return joined.isEmpty() ? null : joined;
    }
}
