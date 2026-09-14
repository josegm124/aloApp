package com.cead.platform.application.setup;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Generates the raw, single-use setup token handed to the browser, and hashes a raw token back
 * into the lookup key {@link com.cead.platform.domain.setup.SetupSessionRepository} stores (Stage
 * 4 B2: only the hash is ever persisted). Same security shape as F001's refresh-token
 * generator/hasher (256-bit {@code SecureRandom}, SHA-256, URL-safe unpadded base64) - kept as its
 * own small utility rather than reusing {@code RefreshTokenGenerator}/{@code RefreshTokenHasher}
 * since those are refresh-token-domain types, not a generic token primitive.
 *
 * <p>Public: platform-service's read-only setup-page Lambda ({@code IntegrationSetupPageLambdaHandler})
 * also needs {@link #hash} to {@code peek} a session by the raw token in the URL, without pulling
 * in either use case (peeking has no business logic to speak of - see that class's javadoc).
 */
public final class SetupToken {

    private static final int TOKEN_BYTES = 32; // 256 bits
    private static final SecureRandom RANDOM = new SecureRandom();

    private SetupToken() {}

    public record Generated(String rawToken, String tokenHash) {}

    public static Generated generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new Generated(rawToken, hash(rawToken));
    }

    public static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hashed);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is a mandatory JDK algorithm (JLS platform requirement) - this cannot happen.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
