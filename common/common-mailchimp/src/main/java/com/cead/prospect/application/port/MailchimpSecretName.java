package com.cead.prospect.application.port;

/**
 * The credentials the Mailchimp service can ask for.
 *
 * <p>An enum rather than free-form strings: it makes the full set of required credentials
 * discoverable, keeps the Keychain lookup keys in one place, and means a typo is a compile error
 * instead of a runtime "secret not found". Implements the provider-agnostic {@link SecretKey} so
 * {@link SecretProvider} (from {@code common-core}) never needs to know Mailchimp exists.
 *
 * <p>{@code account} holds the macOS Keychain <b>service</b> string for this credential — each
 * secret is registered under its own service name, not a shared service with per-secret accounts.
 * Lookups therefore key on {@code -s <account()>} alone; see {@link
 * com.cead.prospect.infrastructure.security.MacOsKeychainSecretProvider}.
 */
public enum MailchimpSecretName implements SecretKey {

    /**
     * Mailchimp Marketing API key. Used as the HTTP Basic password.
     *
     * <p>Registered under the service {@code prospect-automation-mailchimp-clave-apy} — verified
     * empirically: its stored value is shaped like a real key ({@code <hash>-<dc>}), while
     * {@code prospect-automation-mailchimp-api-key} is not. Never confirmed by reading the value
     * itself (that never happens anywhere in this codebase); the derived-prefix shape check that
     * caught this is in {@code MailchimpCredentialsResolver}.
     */
    MAILCHIMP_API_KEY("prospect-automation-mailchimp-clave-apy", "Mailchimp Marketing API key"),

    /**
     * Mailchimp data-center prefix, e.g. {@code us21}. It is the {@code {server}} part of
     * {@code https://{server}.api.mailchimp.com/3.0}. Not strictly a secret, but stored alongside
     * the key so a single Keychain entry set fully configures the provider. In practice this entry
     * does not hold a bare prefix, so {@code MailchimpCredentialsResolver} derives the prefix from
     * the API key instead — this constant is kept for the (rare) setup where it does.
     */
    MAILCHIMP_SERVER_PREFIX(
            "prospect-automation-mailchimp-api-key", "Mailchimp data center prefix (e.g. us21)");

    private final String account;
    private final String description;

    MailchimpSecretName(String account, String description) {
        this.account = account;
        this.description = description;
    }

    @Override
    public String account() {
        return account;
    }

    @Override
    public String description() {
        return description;
    }
}
