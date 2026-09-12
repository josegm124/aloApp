package com.cead.platform.application.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.domain.token.InvalidRefreshTokenException;
import com.cead.platform.domain.token.InvalidRefreshTokenException.Reason;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.infrastructure.token.JwtAccessTokenService;
import com.cead.platform.infrastructure.token.SecureRandomRefreshTokenGenerator;
import com.cead.platform.infrastructure.token.Sha256RefreshTokenHasher;
import com.cead.platform.support.InMemoryRefreshTokenRepository;
import com.cead.platform.support.TestSigningKeys;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RefreshTokenServiceTest {

    private static final Duration ACCESS_TTL = Duration.ofMinutes(15);
    private static final Duration REFRESH_TTL = Duration.ofDays(30);

    private final InMemoryRefreshTokenRepository repository = new InMemoryRefreshTokenRepository();
    private final String signingKey = TestSigningKeys.generate();

    private RefreshTokenService serviceAt(Instant instant) {
        Clock clock = Clock.fixed(instant, ZoneOffset.UTC);
        PlatformAuthProperties properties = new PlatformAuthProperties(ACCESS_TTL, REFRESH_TTL, signingKey);
        JwtAccessTokenService accessTokenService = new JwtAccessTokenService(clock, properties);
        return new RefreshTokenService(
                repository,
                new SecureRandomRefreshTokenGenerator(),
                new Sha256RefreshTokenHasher(),
                accessTokenService,
                clock,
                properties);
    }

    @Test
    void startNewSessionIssuesAnAccessAndRefreshToken() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        TokenPair pair = serviceAt(t0).startNewSession(UserId.generate());

        assertThat(pair.accessToken()).isNotBlank();
        assertThat(pair.refreshToken()).isNotBlank();
        assertThat(pair.refreshTokenExpiresAt()).isEqualTo(t0.plus(REFRESH_TTL));
    }

    @Test
    void rotationIssuesNewPairAndInvalidatesTheOldToken() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        UserId userId = UserId.generate();
        TokenPair first = serviceAt(t0).startNewSession(userId);

        TokenPair rotated = serviceAt(t0.plusSeconds(60)).rotate(first.refreshToken());

        assertThat(rotated.refreshToken()).isNotEqualTo(first.refreshToken());
        assertThat(rotated.accessToken()).isNotEqualTo(first.accessToken());

        // The old token is now invalid - not just "different", genuinely rejected.
        assertThatThrownBy(() -> serviceAt(t0.plusSeconds(61)).rotate(first.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .extracting(e -> ((InvalidRefreshTokenException) e).reason())
                .isEqualTo(Reason.REUSE_DETECTED);
    }

    @Test
    void expiredRefreshTokenIsRejected() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        TokenPair issued = serviceAt(t0).startNewSession(UserId.generate());

        Instant afterExpiry = t0.plus(REFRESH_TTL).plusSeconds(1);
        assertThatThrownBy(() -> serviceAt(afterExpiry).rotate(issued.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .extracting(e -> ((InvalidRefreshTokenException) e).reason())
                .isEqualTo(Reason.EXPIRED);
    }

    @Test
    void reuseOfARotatedTokenFailsAndRevokesTheWholeFamily() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        UserId userId = UserId.generate();
        TokenPair first = serviceAt(t0).startNewSession(userId);
        TokenPair rotated = serviceAt(t0.plusSeconds(60)).rotate(first.refreshToken());

        // Reusing the superseded token fails...
        assertThatThrownBy(() -> serviceAt(t0.plusSeconds(120)).rotate(first.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);

        // ...and the reuse response revokes the *entire* family, so even the legitimately-rotated
        // token that replaced it no longer works either.
        assertThatThrownBy(() -> serviceAt(t0.plusSeconds(121)).rotate(rotated.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .extracting(e -> ((InvalidRefreshTokenException) e).reason())
                .isEqualTo(Reason.REUSE_DETECTED);
    }

    @Test
    void logoutRevokesTheSessionSoASubsequentRefreshIsRejected() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        TokenPair issued = serviceAt(t0).startNewSession(UserId.generate());

        serviceAt(t0.plusSeconds(30)).revokeSession(issued.refreshToken());

        assertThatThrownBy(() -> serviceAt(t0.plusSeconds(60)).rotate(issued.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .extracting(e -> ((InvalidRefreshTokenException) e).reason())
                .isEqualTo(Reason.REUSE_DETECTED);
    }

    @Test
    void logoutOnOneSessionDoesNotRevokeAnUnrelatedSessionForTheSameUser() {
        // Same user, two independent sessions (e.g. laptop + mobile) - each startNewSession call
        // mints its own familyId, so they must not be able to affect each other.
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        UserId userId = UserId.generate();
        TokenPair laptop = serviceAt(t0).startNewSession(userId);
        TokenPair mobile = serviceAt(t0.plusSeconds(1)).startNewSession(userId);

        serviceAt(t0.plusSeconds(30)).revokeSession(laptop.refreshToken());

        assertThatThrownBy(() -> serviceAt(t0.plusSeconds(60)).rotate(laptop.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);

        // The unrelated mobile session is untouched: it can still rotate successfully.
        TokenPair rotatedMobile = serviceAt(t0.plusSeconds(60)).rotate(mobile.refreshToken());
        assertThat(rotatedMobile.refreshToken()).isNotBlank();
    }

    @Test
    void reuseDetectionInOneFamilyDoesNotRevokeAnUnrelatedFamilyForTheSameUser() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        UserId userId = UserId.generate();
        TokenPair laptop = serviceAt(t0).startNewSession(userId);
        TokenPair mobile = serviceAt(t0.plusSeconds(1)).startNewSession(userId);

        // Rotate laptop's family once, then reuse the superseded token to trigger reuse detection.
        serviceAt(t0.plusSeconds(10)).rotate(laptop.refreshToken());
        assertThatThrownBy(() -> serviceAt(t0.plusSeconds(20)).rotate(laptop.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .extracting(e -> ((InvalidRefreshTokenException) e).reason())
                .isEqualTo(Reason.REUSE_DETECTED);

        // Mobile's family is a different family entirely - reuse detection in laptop's family
        // must not have revoked it.
        TokenPair rotatedMobile = serviceAt(t0.plusSeconds(30)).rotate(mobile.refreshToken());
        assertThat(rotatedMobile.refreshToken()).isNotBlank();
    }

    @Test
    void unknownRefreshTokenIsRejected() {
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");

        assertThatThrownBy(() -> serviceAt(t0).rotate("a-token-that-was-never-issued"))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .extracting(e -> ((InvalidRefreshTokenException) e).reason())
                .isEqualTo(Reason.NOT_FOUND);
    }
}
