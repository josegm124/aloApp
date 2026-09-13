package com.cead.platform.support;

import com.cead.platform.domain.secret.SecretNotFoundException;
import com.cead.platform.domain.secret.SecretStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Unit-test-only double. Never used in production. */
public class InMemorySecretStore implements SecretStore {

    private final Map<String, String> values = new ConcurrentHashMap<>();

    @Override
    public void store(String secretRef, String value) {
        values.put(secretRef, value);
    }

    @Override
    public String retrieve(String secretRef) {
        String value = values.get(secretRef);
        if (value == null) {
            throw new SecretNotFoundException(secretRef);
        }
        return value;
    }

    @Override
    public void delete(String secretRef) {
        values.remove(secretRef);
    }
}
