package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.cead.platform.application.auth.LoginUseCase;
import com.cead.platform.application.auth.LogoutUseCase;
import com.cead.platform.application.auth.RefreshTokenService;
import com.cead.platform.application.auth.RefreshUseCase;
import com.cead.platform.application.auth.RegisterUserUseCase;
import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.domain.token.AccessTokenService;
import com.cead.platform.infrastructure.security.BCryptPasswordHasher;
import com.cead.platform.infrastructure.token.JwtAccessTokenService;
import com.cead.platform.infrastructure.token.SecureRandomRefreshTokenGenerator;
import com.cead.platform.infrastructure.token.Sha256RefreshTokenHasher;
import com.cead.platform.support.InMemoryRefreshTokenRepository;
import com.cead.platform.support.InMemoryUserRepository;
import java.time.Clock;
import java.time.Duration;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

/** Wires F001's use cases against InMemory repositories - the same pattern F001's own tests use. */
final class LambdaTestFixtures {

    final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    final AccessTokenService accessTokenService;
    final RegisterUserUseCase registerUserUseCase;
    final LoginUseCase loginUseCase;
    final RefreshUseCase refreshUseCase;
    final LogoutUseCase logoutUseCase;

    LambdaTestFixtures() {
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        PlatformAuthProperties properties =
                new PlatformAuthProperties(
                        Duration.ofMinutes(15), Duration.ofDays(30), Base64.getEncoder().encodeToString(keyBytes));

        var userRepository = new InMemoryUserRepository();
        var refreshTokenRepository = new InMemoryRefreshTokenRepository();
        var passwordHasher = new BCryptPasswordHasher();
        this.accessTokenService = new JwtAccessTokenService(clock, properties);
        RefreshTokenService refreshTokenService =
                new RefreshTokenService(
                        refreshTokenRepository,
                        new SecureRandomRefreshTokenGenerator(),
                        new Sha256RefreshTokenHasher(),
                        accessTokenService,
                        clock,
                        properties);

        this.registerUserUseCase = new RegisterUserUseCase(userRepository, passwordHasher, clock);
        this.loginUseCase = new LoginUseCase(userRepository, passwordHasher, refreshTokenService);
        this.refreshUseCase = new RefreshUseCase(refreshTokenService);
        this.logoutUseCase = new LogoutUseCase(refreshTokenService);
    }

    static APIGatewayProxyRequestEvent eventWithBody(String json) {
        return new APIGatewayProxyRequestEvent().withBody(json);
    }
}
