package com.cead.prospect.application.port;

/**
 * Outbound port for reading credentials.
 *
 * <p>The application layer asks for a secret <em>by name</em> and never learns where it physically
 * lives. The macOS Keychain adapter is one implementation; a test double is another. This is what
 * keeps {@code /usr/bin/security} out of every layer except its own adapter.
 *
 * <p>Implementations must never log, cache to disk, or otherwise expose the returned value.
 */
public interface SecretProvider {

    /**
     * Returns the value stored for the given secret.
     *
     * @throws com.cead.prospect.exception.SecretNotFoundException if the secret is not registered
     */
    String require(SecretKey name);

    /**
     * Reports whether the secret is registered, without returning it.
     *
     * <p>Used by the health/configuration endpoint so a caller can tell "not configured" from
     * "configured but rejected by the provider" without any value leaving the adapter.
     */
    boolean isConfigured(SecretKey name);
}
