package com.cead.platform.domain.user;

/**
 * Outbound port for password hashing. The raw password must never be persisted, logged, or
 * returned - only {@link #hash} the caller stores.
 */
public interface PasswordHasher {

    String hash(String rawPassword);

    boolean matches(String rawPassword, String hash);
}
