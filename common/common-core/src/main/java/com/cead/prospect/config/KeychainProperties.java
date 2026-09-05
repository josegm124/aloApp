package com.cead.prospect.config;

import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * macOS Keychain lookup settings.
 *
 * <p>{@code serviceName} is the Keychain "service" every secret is filed under; the account name
 * comes from {@link com.cead.prospect.application.port.SecretName}. Only the service name is
 * configurable — the values themselves never appear in configuration.
 */
@ConfigurationProperties(prefix = "app.keychain")
@Validated
public record KeychainProperties(@NotBlank String serviceName, Duration lookupTimeout) {

    public KeychainProperties {
        lookupTimeout = lookupTimeout == null ? Duration.ofSeconds(10) : lookupTimeout;
    }
}
