package com.meetingknowledge.common.secret;

import java.util.Optional;

/**
 * Reads secrets from process environment variables - today's actual behavior (.env loaded by
 * docker-compose/shell export), just behind the {@link SecretSource} port.
 */
public class EnvSecretSource implements SecretSource {

    @Override
    public Optional<String> get(String name) {
        String value = System.getenv(name);
        return (value == null || value.isBlank()) ? Optional.empty() : Optional.of(value);
    }
}
