package com.cead.prospect.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.prospect.application.port.SecretKey;
import com.cead.prospect.config.KeychainProperties;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Verifies the full store-and-read cycle against the real Keychain.
 *
 * <p><b>Opt-in.</b> It is skipped unless {@code PROSPECT_KEYCHAIN_IT=1} is set, because it writes an
 * item to the developer's login keychain — a harmless, uniquely-named dummy that it deletes again,
 * but still their credential store, and it may raise an access prompt. Nobody's keychain should be
 * touched by an ordinary {@code mvn test}.
 *
 * <p>Run it with:
 *
 * <pre>
 * PROSPECT_KEYCHAIN_IT=1 ./mvnx test -Dtest=MacOsKeychainSecretProviderRoundTripIT
 * </pre>
 */
@EnabledOnOs(OS.MAC)
@EnabledIfEnvironmentVariable(named = "PROSPECT_KEYCHAIN_IT", matches = "1")
class MacOsKeychainSecretProviderRoundTripIT {

    private static final String TEST_VALUE = "dummy-value-not-a-real-credential";

    private record TestSecretKey(String account, String description) implements SecretKey {}

    private final TestSecretKey storedKey = new TestSecretKey("selftest-stored", "stored test secret");
    private final TestSecretKey missingKey = new TestSecretKey("selftest-missing", "missing test secret");

    private String serviceName;
    private MacOsKeychainSecretProvider provider;

    @BeforeEach
    void setUp() throws Exception {
        serviceName = "prospect-automation-selftest-" + UUID.randomUUID();
        provider =
                new MacOsKeychainSecretProvider(
                        new KeychainProperties(serviceName, Duration.ofSeconds(15)));

        run(
                List.of(
                        "/usr/bin/security", "add-generic-password",
                        "-s", serviceName,
                        "-a", storedKey.account(),
                        "-w", TEST_VALUE));
    }

    @AfterEach
    void tearDown() throws Exception {
        run(
                List.of(
                        "/usr/bin/security", "delete-generic-password",
                        "-s", serviceName,
                        "-a", storedKey.account()));
    }

    @Test
    @DisplayName("a stored credential is reported as configured and read back unchanged")
    void readsBackStoredSecret() {
        assertThat(provider.isConfigured(storedKey)).isTrue();
        assertThat(provider.require(storedKey)).isEqualTo(TEST_VALUE);
    }

    @Test
    @DisplayName("a different account under the same service is still reported as missing")
    void otherAccountsRemainMissing() {
        assertThat(provider.isConfigured(missingKey)).isFalse();
    }

    private void run(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        process.getInputStream().readAllBytes();
        process.waitFor(20, TimeUnit.SECONDS);
    }
}
