package com.cead.platform.application.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.domain.user.InvalidCredentialsException;
import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.infrastructure.security.BCryptPasswordHasher;
import com.cead.platform.infrastructure.token.JwtAccessTokenService;
import com.cead.platform.infrastructure.token.SecureRandomRefreshTokenGenerator;
import com.cead.platform.infrastructure.token.Sha256RefreshTokenHasher;
import com.cead.platform.support.InMemoryRefreshTokenRepository;
import com.cead.platform.support.InMemoryUserRepository;
import com.cead.platform.support.TestSigningKeys;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginUseCaseTest {

    private final InMemoryUserRepository userRepository = new InMemoryUserRepository();
    private final BCryptPasswordHasher passwordHasher = new BCryptPasswordHasher();
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private final LoginUseCase loginUseCase;

    LoginUseCaseTest() {
        PlatformAuthProperties properties =
                new PlatformAuthProperties(Duration.ofMinutes(15), Duration.ofDays(30), TestSigningKeys.generate());
        RefreshTokenService refreshTokenService =
                new RefreshTokenService(
                        new InMemoryRefreshTokenRepository(),
                        new SecureRandomRefreshTokenGenerator(),
                        new Sha256RefreshTokenHasher(),
                        new JwtAccessTokenService(clock, properties),
                        clock,
                        properties);
        this.loginUseCase = new LoginUseCase(userRepository, passwordHasher, refreshTokenService);
    }

    private void givenRegisteredUser(String email, String rawPassword) {
        userRepository.save(
                new User(UserId.generate(), email, passwordHasher.hash(rawPassword), "Test User", clock.instant()));
    }

    @Test
    void validLoginReturnsAnAccessAndRefreshToken() {
        givenRegisteredUser("user@example.com", "correct-password");

        TokenPair pair = loginUseCase.execute(new LoginCommand("user@example.com", "correct-password"));

        assertThat(pair.accessToken()).isNotBlank();
        assertThat(pair.refreshToken()).isNotBlank();
    }

    @Test
    void wrongPasswordIsRejected() {
        givenRegisteredUser("user@example.com", "correct-password");

        assertThatThrownBy(() -> loginUseCase.execute(new LoginCommand("user@example.com", "wrong-password")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void unknownEmailIsRejectedWithTheSameErrorAsAWrongPassword() {
        assertThatThrownBy(() -> loginUseCase.execute(new LoginCommand("nobody@example.com", "whatever")))
                .isInstanceOf(InvalidCredentialsException.class);
    }
}
