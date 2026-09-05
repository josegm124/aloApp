package com.cead.prospect.application.port;

/**
 * The credentials the Lusha service can ask for.
 *
 * <p>An enum rather than a free-form string: keeps the Keychain lookup key in one place and makes a
 * typo a compile error instead of a runtime "secret not found". Implements the provider-agnostic
 * {@link SecretKey} so {@link SecretProvider} (from {@code common-core}) never needs to know Lusha
 * exists.
 */
public enum LushaSecretName implements SecretKey {

    /** Lusha API key. Sent in the {@code api_key} header. */
    LUSHA_API_KEY("prospect-automation-lusha-api-apy", "Lusha API key");

    private final String account;
    private final String description;

    LushaSecretName(String account, String description) {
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
