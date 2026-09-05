package com.cead.prospect.application.port;

/**
 * Identifies one credential a {@link SecretProvider} can be asked for.
 *
 * <p>Kept as an interface, not a shared enum, so each service can declare exactly the credentials
 * it needs (e.g. a Mailchimp-only enum, a Lusha-only enum) without depending on another service's
 * vocabulary. {@link com.cead.prospect.infrastructure.security.MacOsKeychainSecretProvider} works
 * against this interface alone and never needs to know which concrete enum implements it.
 */
public interface SecretKey {

    /** The macOS Keychain account name for this secret. */
    String account();

    /** Human-readable description, used in error messages and the configuration endpoint. */
    String description();
}
