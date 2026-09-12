package com.cead.platform.application.auth;

import com.cead.platform.domain.user.DuplicateEmailException;
import com.cead.platform.domain.user.PasswordHasher;
import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.domain.user.UserRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;

@Service
public class RegisterUserUseCase {

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final Clock clock;

    public RegisterUserUseCase(UserRepository userRepository, PasswordHasher passwordHasher, Clock clock) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.clock = clock;
    }

    public User execute(RegisterUserCommand command) {
        String email = command.email().trim().toLowerCase();
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateEmailException("An account with this email already exists.");
        }

        User user =
                new User(
                        UserId.generate(),
                        email,
                        passwordHasher.hash(command.rawPassword()),
                        command.displayName(),
                        clock.instant());
        return userRepository.save(user);
    }
}
