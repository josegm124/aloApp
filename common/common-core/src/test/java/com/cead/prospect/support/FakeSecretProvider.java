package com.cead.prospect.support;

import com.cead.prospect.application.port.SecretKey;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.exception.SecretNotFoundException;
import java.util.HashMap;
import java.util.Map;

/**
 * In-memory {@link SecretProvider} for tests.
 *
 * <p>Exists so that no test ever touches the real macOS Keychain: tests must not depend on a
 * developer's machine state, and must never risk prompting for Keychain access in CI.
 */
public class FakeSecretProvider implements SecretProvider {

    private final Map<SecretKey, String> values = new HashMap<>();

    public FakeSecretProvider with(SecretKey name, String value) {
        values.put(name, value);
        return this;
    }

    @Override
    public String require(SecretKey name) {
        String value = values.get(name);
        if (value == null) {
            throw new SecretNotFoundException(
                    "missing test secret " + name, "FakeSecretProvider has no value for " + name);
        }
        return value;
    }

    @Override
    public boolean isConfigured(SecretKey name) {
        return values.containsKey(name);
    }
}
