package com.cead.platform.domain.token;

/**
 * Outbound port for hashing a raw refresh token before persistence.
 *
 * <p>Deliberately a plain deterministic hash, not a slow/salted hash like BCrypt: the raw value is
 * already a high-entropy cryptographic random token (unlike a human password), so brute-forcing
 * the hash is infeasible regardless, and determinism is what lets the repository look a token up
 * directly by its hash instead of scanning every stored token to find a salted match.
 */
public interface RefreshTokenHasher {

    String hash(String rawToken);
}
