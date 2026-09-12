package com.cead.platform.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Auth token lifetimes and signing material. The 15-minute access TTL and 30-day refresh TTL
 * defaults are the confirmed, final V1 values (see EPCC_PLAN.md D1) - they are defaults here
 * only so tests and config can override them explicitly, not because the value is undecided.
 */
@ConfigurationProperties(prefix = "app.platform.auth")
public record PlatformAuthProperties(
        Duration accessTokenTtl, Duration refreshTokenTtl, String jwtSigningKey) {

    public PlatformAuthProperties {
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(15) : accessTokenTtl;
        refreshTokenTtl = refreshTokenTtl == null ? Duration.ofDays(30) : refreshTokenTtl;
        if (jwtSigningKey == null || jwtSigningKey.isBlank()) {
            throw new IllegalStateException(
                    "app.platform.auth.jwt-signing-key must be configured (base64, >= 256 bits)");
        }
    }
}
