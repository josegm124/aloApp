package com.cead.prospect.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Account-level fields Mailchimp requires to create a brand-new audience (list), but which have
 * nothing to do with any single import request — the same postal address and permission reminder
 * apply to every audience this account will ever create.
 *
 * <p>Deliberately left blank by default. {@link #isComplete()} is checked before this application
 * ever calls {@code POST /lists}, so an incomplete setup fails fast and locally with a
 * {@link com.cead.prospect.exception.ConfigurationException} instead of a confusing 400 from
 * Mailchimp itself. Importing into an <em>existing</em> audience (by its exact name) never touches
 * this configuration at all.
 */
@ConfigurationProperties(prefix = "app.mailchimp.audience-defaults")
public record MailchimpAudienceDefaultsProperties(
        Contact contact,
        String permissionReminder,
        CampaignDefaults campaignDefaults,
        boolean emailTypeOption) {

    public boolean isComplete() {
        return contact != null
                && contact.isComplete()
                && notBlank(permissionReminder)
                && campaignDefaults != null
                && campaignDefaults.isComplete();
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** Mailchimp's required postal address for any audience — CAN-SPAM compliance, not this app. */
    public record Contact(
            String company, String address1, String city, String state, String zip, String country) {

        boolean isComplete() {
            return notBlank(company)
                    && notBlank(address1)
                    && notBlank(city)
                    && notBlank(state)
                    && notBlank(zip)
                    && notBlank(country);
        }
    }

    /** Applied to every campaign created for the audience unless a request overrides it later. */
    public record CampaignDefaults(String fromName, String fromEmail, String subject, String language) {

        public CampaignDefaults {
            language = notBlank(language) ? language : "en";
        }

        boolean isComplete() {
            return notBlank(fromName) && notBlank(fromEmail) && notBlank(subject);
        }
    }
}
