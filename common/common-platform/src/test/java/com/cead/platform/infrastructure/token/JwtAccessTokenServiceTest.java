package com.cead.platform.infrastructure.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.domain.token.AccessTokenClaims;
import com.cead.platform.domain.token.InvalidAccessTokenException;
import com.cead.platform.domain.token.InvalidAccessTokenException.Reason;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.TestSigningKeys;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class JwtAccessTokenServiceTest {

    private final Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
    private final String signingKey = TestSigningKeys.generate();

    private JwtAccessTokenService serviceAt(Instant instant, String key) {
        Clock clock = Clock.fixed(instant, ZoneOffset.UTC);
        PlatformAuthProperties properties =
                new PlatformAuthProperties(Duration.ofMinutes(15), Duration.ofDays(30), key);
        return new JwtAccessTokenService(clock, properties);
    }

    @Test
    void validAccessTokenReturnsClaims() {
        JwtAccessTokenService service = serviceAt(t0, signingKey);
        UserId userId = UserId.generate();

        String jwt = service.issue(userId);
        AccessTokenClaims claims = service.validate(jwt);

        assertThat(claims.userId()).isEqualTo(userId);
        assertThat(claims.issuedAt()).isEqualTo(t0);
        assertThat(claims.expiresAt()).isEqualTo(t0.plus(Duration.ofMinutes(15)));
    }

    @Test
    void expiredAccessTokenIsRejected() {
        JwtAccessTokenService issuer = serviceAt(t0, signingKey);
        String jwt = issuer.issue(UserId.generate());

        JwtAccessTokenService validatorLater = serviceAt(t0.plus(Duration.ofMinutes(16)), signingKey);

        assertThatThrownBy(() -> validatorLater.validate(jwt))
                .isInstanceOf(InvalidAccessTokenException.class)
                .extracting(e -> ((InvalidAccessTokenException) e).reason())
                .isEqualTo(Reason.EXPIRED);
    }

    @Test
    void malformedTokenIsRejected() {
        JwtAccessTokenService service = serviceAt(t0, signingKey);

        assertThatThrownBy(() -> service.validate("not-a-jwt-at-all"))
                .isInstanceOf(InvalidAccessTokenException.class)
                .extracting(e -> ((InvalidAccessTokenException) e).reason())
                .isEqualTo(Reason.MALFORMED);
    }

    @Test
    void invalidSignatureIsRejected() {
        JwtAccessTokenService issuer = serviceAt(t0, signingKey);
        String jwt = issuer.issue(UserId.generate());

        JwtAccessTokenService validatorWithDifferentKey = serviceAt(t0, TestSigningKeys.generate());

        assertThatThrownBy(() -> validatorWithDifferentKey.validate(jwt))
                .isInstanceOf(InvalidAccessTokenException.class)
                .extracting(e -> ((InvalidAccessTokenException) e).reason())
                .isEqualTo(Reason.BAD_SIGNATURE);
    }
}
