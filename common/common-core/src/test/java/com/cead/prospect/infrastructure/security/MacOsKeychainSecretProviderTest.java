package com.cead.prospect.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.prospect.application.port.SecretKey;
import com.cead.prospect.config.KeychainProperties;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Contract of the macOS Keychain adapter, against the real {@code /usr/bin/security}, using a
 * throwaway {@link SecretKey} rather than any one service's real credential names — this class
 * lives in {@code common-core} and must not know Mailchimp or Lusha exist.
 *
 * <p>Every account name here is a fresh random UUID, so these assertions never depend on anything
 * actually being registered in the developer's Keychain — that would make this test flaky across
 * machines. The round trip — store a value, read it back — is exercised in
 * {@code MacOsKeychainSecretProviderRoundTripIT}, which is opt-in for the same reason.
 */
@EnabledOnOs(OS.MAC)
class MacOsKeychainSecretProviderTest {

    private record TestSecretKey(String account, String description) implements SecretKey {}

    private MacOsKeychainSecretProvider defaultProvider() {
        return new MacOsKeychainSecretProvider(
                new KeychainProperties("prospect-automation-test", Duration.ofSeconds(10)));
    }

    @Test
    @DisplayName("an unregistered secret is reported as not configured, without throwing")
    void unregisteredSecretIsNotConfigured() {
        MacOsKeychainSecretProvider provider = defaultProvider();
        TestSecretKey key =
                new TestSecretKey("prospect-automation-test-" + UUID.randomUUID(), "test secret");

        assertThat(provider.isConfigured(key)).isFalse();
    }

    @Test
    @DisplayName("a lookup completes well within its timeout")
    void lookupIsBounded() {
        MacOsKeychainSecretProvider provider =
                new MacOsKeychainSecretProvider(
                        new KeychainProperties(
                                "prospect-automation-test-" + UUID.randomUUID(),
                                Duration.ofSeconds(5)));
        TestSecretKey key =
                new TestSecretKey("prospect-automation-test-" + UUID.randomUUID(), "test secret");

        long start = System.currentTimeMillis();
        provider.isConfigured(key);
        long elapsed = System.currentTimeMillis() - start;

        assertThat(elapsed).isLessThan(5_000);
    }
}
