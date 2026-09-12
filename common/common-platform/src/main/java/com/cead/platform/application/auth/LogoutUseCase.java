package com.cead.platform.application.auth;

import org.springframework.stereotype.Service;

/**
 * {@code POST /auth/logout}. Public at the API Gateway boundary (D2) - it must work even when the
 * caller's access JWT has already expired, and it validates the presented refresh token before
 * revoking its session, the same way {@link RefreshUseCase} does.
 */
@Service
public class LogoutUseCase {

    private final RefreshTokenService refreshTokenService;

    public LogoutUseCase(RefreshTokenService refreshTokenService) {
        this.refreshTokenService = refreshTokenService;
    }

    public void execute(LogoutCommand command) {
        refreshTokenService.revokeSession(command.rawRefreshToken());
    }
}
