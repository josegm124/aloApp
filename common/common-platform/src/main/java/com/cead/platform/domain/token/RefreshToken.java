package com.cead.platform.domain.token;

import com.cead.platform.domain.user.UserId;
import java.time.Instant;

/**
 * A single issued refresh token, stored by its hash only - {@code tokenHash} is never the raw
 * value the client holds. {@code familyId} links every token descended from the same login
 * through successive rotations, so a whole session can be revoked at once (logout, or reuse
 * detection) without tracking each individual token.
 *
 * <p>{@code revoked} does double duty: it is set on the old token the instant it is rotated away
 * (one-time use), and on every token in a family during logout or reuse-triggered revocation.
 * Presenting an already-revoked token again is exactly the "reuse of a rotated token" signal.
 */
public record RefreshToken(
        String id,
        UserId userId,
        String familyId,
        String tokenHash,
        Instant issuedAt,
        Instant expiresAt,
        boolean revoked) {

    public RefreshToken revoke() {
        return new RefreshToken(id, userId, familyId, tokenHash, issuedAt, expiresAt, true);
    }
}
