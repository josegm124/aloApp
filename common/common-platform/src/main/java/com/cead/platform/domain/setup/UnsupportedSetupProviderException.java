package com.cead.platform.domain.setup;

/**
 * Thrown when {@code POST /integrations/{provider}/setup} names a provider this direct-credential
 * flow does not support - either a typo/unknown value, or Gmail, which deliberately keeps its own
 * OAuth connect flow (Stage 4 B7) and is never onboarded through a setup token.
 */
public class UnsupportedSetupProviderException extends RuntimeException {

    private final String provider;

    public UnsupportedSetupProviderException(String provider) {
        super("Provider '" + provider + "' does not support direct-credential setup.");
        this.provider = provider;
    }

    public String provider() {
        return provider;
    }
}
