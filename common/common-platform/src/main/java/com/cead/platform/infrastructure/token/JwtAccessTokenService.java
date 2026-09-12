package com.cead.platform.infrastructure.token;

import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.domain.token.AccessTokenClaims;
import com.cead.platform.domain.token.AccessTokenService;
import com.cead.platform.domain.token.InvalidAccessTokenException;
import com.cead.platform.domain.token.InvalidAccessTokenException.Reason;
import com.cead.platform.domain.user.UserId;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * 15-minute access JWTs, claims limited to {@code sub}/{@code iat}/{@code exp} (D1, final). No
 * provider credentials, entitlement state, or other user data ever go into a claim.
 */
@Component
public class JwtAccessTokenService implements AccessTokenService {

    private final Clock clock;
    private final Duration accessTokenTtl;
    private final SecretKey signingKey;

    public JwtAccessTokenService(Clock clock, PlatformAuthProperties properties) {
        this.clock = clock;
        this.accessTokenTtl = properties.accessTokenTtl();
        this.signingKey = Keys.hmacShaKeyFor(Base64.getDecoder().decode(properties.jwtSigningKey()));
    }

    @Override
    public String issue(UserId userId) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(userId.value())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(accessTokenTtl)))
                .signWith(signingKey)
                .compact();
    }

    @Override
    public AccessTokenClaims validate(String jwt) {
        try {
            // jjwt checks the `exp` claim against its own Clock abstraction, which otherwise reads
            // the real system time - wiring it to this service's injected java.time.Clock is what
            // makes expiry deterministic (and testable with a fixed clock) instead of wall-clock-only.
            Claims claims =
                    Jwts.parser()
                            .verifyWith(signingKey)
                            .clock(() -> Date.from(clock.instant()))
                            .build()
                            .parseSignedClaims(jwt)
                            .getPayload();
            return new AccessTokenClaims(
                    new UserId(claims.getSubject()),
                    claims.getIssuedAt().toInstant(),
                    claims.getExpiration().toInstant());
        } catch (ExpiredJwtException e) {
            throw new InvalidAccessTokenException(Reason.EXPIRED, "Access token has expired.");
        } catch (SignatureException e) {
            throw new InvalidAccessTokenException(Reason.BAD_SIGNATURE, "Access token signature is invalid.");
        } catch (MalformedJwtException | IllegalArgumentException e) {
            throw new InvalidAccessTokenException(Reason.MALFORMED, "Access token is malformed.");
        } catch (JwtException e) {
            // Catch-all for any other jjwt failure mode - treated as malformed rather than trusted.
            throw new InvalidAccessTokenException(Reason.MALFORMED, "Access token could not be validated.");
        }
    }
}
