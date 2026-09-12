package com.cead.platform.application.auth;

import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.domain.token.AccessTokenService;
import com.cead.platform.domain.token.InvalidRefreshTokenException;
import com.cead.platform.domain.token.InvalidRefreshTokenException.Reason;
import com.cead.platform.domain.token.RefreshToken;
import com.cead.platform.domain.token.RefreshTokenGenerator;
import com.cead.platform.domain.token.RefreshTokenHasher;
import com.cead.platform.domain.token.RefreshTokenRepository;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Owns the whole refresh-token session lifecycle: starting a session at login, rotating on
 * refresh, and revoking on logout or on detected reuse (D1, final).
 *
 * <p>Every token descended from one login shares a {@code familyId}. Rotation replaces the
 * presented token with a new one in the same family; presenting an already-rotated (or already
 * revoked) token again is treated as reuse and revokes the entire family, not just that token.
 */
@Service
public class RefreshTokenService {

    private final RefreshTokenRepository repository;
    private final RefreshTokenGenerator generator;
    private final RefreshTokenHasher hasher;
    private final AccessTokenService accessTokenService;
    private final Clock clock;
    private final Duration refreshTokenTtl;

    public RefreshTokenService(
            RefreshTokenRepository repository,
            RefreshTokenGenerator generator,
            RefreshTokenHasher hasher,
            AccessTokenService accessTokenService,
            Clock clock,
            PlatformAuthProperties properties) {
        this.repository = repository;
        this.generator = generator;
        this.hasher = hasher;
        this.accessTokenService = accessTokenService;
        this.clock = clock;
        this.refreshTokenTtl = properties.refreshTokenTtl();
    }

    public TokenPair startNewSession(UserId userId) {
        String familyId = UUID.randomUUID().toString();
        return issuePair(userId, familyId);
    }

    public TokenPair rotate(String rawRefreshToken) {
        RefreshToken existing = lookupOrThrow(rawRefreshToken);

        if (existing.revoked()) {
            // Already rotated away (or already logged out) and presented again: treat as a
            // compromise signal and kill the whole session, not just this one token.
            repository.revokeFamily(existing.familyId());
            throw new InvalidRefreshTokenException(
                    Reason.REUSE_DETECTED, "Refresh token was already used; session revoked.");
        }
        if (existing.expiresAt().isBefore(clock.instant())) {
            throw new InvalidRefreshTokenException(Reason.EXPIRED, "Refresh token has expired.");
        }

        repository.revokeToken(existing.id());
        return issuePair(existing.userId(), existing.familyId());
    }

    public void revokeSession(String rawRefreshToken) {
        RefreshToken existing = lookupOrThrow(rawRefreshToken);
        repository.revokeFamily(existing.familyId());
    }

    private RefreshToken lookupOrThrow(String rawRefreshToken) {
        String hash = hasher.hash(rawRefreshToken);
        return repository
                .findByTokenHash(hash)
                .orElseThrow(
                        () -> new InvalidRefreshTokenException(Reason.NOT_FOUND, "Refresh token is not recognized."));
    }

    private TokenPair issuePair(UserId userId, String familyId) {
        Instant now = clock.instant();
        String rawToken = generator.generate();
        Instant expiresAt = now.plus(refreshTokenTtl);

        RefreshToken stored =
                new RefreshToken(
                        UUID.randomUUID().toString(),
                        userId,
                        familyId,
                        hasher.hash(rawToken),
                        now,
                        expiresAt,
                        false);
        repository.save(stored);

        String accessToken = accessTokenService.issue(userId);
        // Read the expiry back from the token itself rather than recomputing it here, so it can
        // never drift from what AccessTokenService actually put in the JWT's exp claim.
        Instant accessTokenExpiresAt = accessTokenService.validate(accessToken).expiresAt();

        return new TokenPair(accessToken, accessTokenExpiresAt, rawToken, expiresAt);
    }
}
