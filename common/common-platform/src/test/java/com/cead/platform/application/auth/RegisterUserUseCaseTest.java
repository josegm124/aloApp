package com.cead.platform.application.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.user.DuplicateEmailException;
import com.cead.platform.domain.user.User;
import com.cead.platform.infrastructure.security.BCryptPasswordHasher;
import com.cead.platform.support.InMemoryUserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RegisterUserUseCaseTest {

    private final InMemoryUserRepository userRepository = new InMemoryUserRepository();
    private final BCryptPasswordHasher passwordHasher = new BCryptPasswordHasher();
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final RegisterUserUseCase useCase = new RegisterUserUseCase(userRepository, passwordHasher, clock);

    @Test
    void registersANewUserWithAHashedPassword() {
        User user = useCase.execute(new RegisterUserCommand("new@example.com", "s3cret!", "New User"));

        assertThat(user.email()).isEqualTo("new@example.com");
        assertThat(user.passwordHash()).isNotEqualTo("s3cret!");
        assertThat(passwordHasher.matches("s3cret!", user.passwordHash())).isTrue();
    }

    @Test
    void duplicateEmailIsRejected() {
        useCase.execute(new RegisterUserCommand("dup@example.com", "first-pw", "First"));

        assertThatThrownBy(() -> useCase.execute(new RegisterUserCommand("dup@example.com", "second-pw", "Second")))
                .isInstanceOf(DuplicateEmailException.class);
    }

    @Test
    void emailComparisonIsCaseAndWhitespaceInsensitive() {
        useCase.execute(new RegisterUserCommand("Someone@Example.com", "pw", "Someone"));

        assertThatThrownBy(() -> useCase.execute(new RegisterUserCommand("  someone@example.com  ", "pw2", "Dup")))
                .isInstanceOf(DuplicateEmailException.class);
    }
}
