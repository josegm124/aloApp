package com.cead.prospect.domain.model.mailchimp;

import java.util.List;

/**
 * One contact to place into a Mailchimp audience.
 *
 * @param status the subscription status to apply when the contact is new. {@code pending} triggers
 *     a Mailchimp confirmation email (double opt-in); {@code subscribed} does not.
 */
public record MemberUpsert(
        String email,
        String firstName,
        String lastName,
        String company,
        String jobTitle,
        String phone,
        String status,
        List<String> tags) {

    public MemberUpsert {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
