package com.cead.platform.domain.user;

import java.util.Objects;
import java.util.UUID;

/**
 * Canonical aloApp user identity. This is the only value that ever appears as the {@code sub}
 * claim of an access JWT - never an email, never a provider-specific id.
 */
public record UserId(String value) {

    public UserId {
        Objects.requireNonNull(value, "value must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException("value must not be blank");
        }
    }

    public static UserId generate() {
        return new UserId(UUID.randomUUID().toString());
    }
}
