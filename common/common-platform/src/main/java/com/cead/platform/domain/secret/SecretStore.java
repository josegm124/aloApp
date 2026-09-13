package com.cead.platform.domain.secret;

/**
 * Outbound port for provider-credential storage, keyed by the same {@code secretRef} an
 * {@link com.cead.platform.domain.integration.IntegrationMetadata} record points at. Distinct from
 * {@link com.cead.platform.domain.user.PasswordHasher}: this stores and returns a value verbatim
 * (a provider API key or OAuth token an outbound HTTP call needs), it does not hash anything.
 *
 * <p>Implementations must never log a stored or retrieved value.
 */
public interface SecretStore {

    void store(String secretRef, String value);

    String retrieve(String secretRef);

    void delete(String secretRef);
}
