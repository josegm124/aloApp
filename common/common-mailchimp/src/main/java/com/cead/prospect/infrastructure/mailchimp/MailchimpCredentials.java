package com.cead.prospect.infrastructure.mailchimp;

/**
 * Resolved Mailchimp access details for one execution.
 *
 * <p>Package-private to the adapter on purpose: no application or API class can hold this type, so a
 * credential cannot accidentally reach a controller or a DTO.
 *
 * <p>{@code baseUrl} is resolved rather than computed on demand so that an integration test — or a
 * future sandbox environment — can point the adapter at another host without the client knowing.
 *
 * <p>{@code toString} is overridden so that logging the object, or an exception that captured it,
 * cannot print the key.
 */
record MailchimpCredentials(String apiKey, String serverPrefix, String baseUrl) {

    @Override
    public String toString() {
        return "MailchimpCredentials[serverPrefix=%s, baseUrl=%s, apiKey=***]"
                .formatted(serverPrefix, baseUrl);
    }
}
