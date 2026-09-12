package com.cead.platform.domain.token;

import java.util.Optional;

/**
 * Outbound port for refresh-token persistence. Same two-implementation pattern as
 * {@link com.cead.platform.domain.user.UserRepository}: an in-memory unit-test double now, a
 * DynamoDB implementation in F002.
 */
public interface RefreshTokenRepository {

    RefreshToken save(RefreshToken token);

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** Revokes exactly this one token - used when a token is superseded by rotation. */
    void revokeToken(String tokenId);

    /** Revokes every token sharing this family - used by logout and by reuse detection. */
    void revokeFamily(String familyId);
}
