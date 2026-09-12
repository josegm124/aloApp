package com.cead.platform.application.auth;

import com.cead.platform.domain.user.InvalidCredentialsException;
import com.cead.platform.domain.user.PasswordHasher;
import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserRepository;
import org.springframework.stereotype.Service;

@Service
public class LoginUseCase {

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final RefreshTokenService refreshTokenService;

    public LoginUseCase(
            UserRepository userRepository, PasswordHasher passwordHasher, RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.refreshTokenService = refreshTokenService;
    }

    public TokenPair execute(LoginCommand command) {
        String email = command.email().trim().toLowerCase();
        User user =
                userRepository
                        .findByEmail(email)
                        .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password."));

        if (!passwordHasher.matches(command.rawPassword(), user.passwordHash())) {
            throw new InvalidCredentialsException("Invalid email or password.");
        }

        return refreshTokenService.startNewSession(user.id());
    }
}
