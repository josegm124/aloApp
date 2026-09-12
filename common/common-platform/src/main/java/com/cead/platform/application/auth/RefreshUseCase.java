package com.cead.platform.application.auth;

import org.springframework.stereotype.Service;

/**
 * {@code POST /auth/refresh}. Public at the API Gateway boundary (D2) - it validates the
 * presented refresh token against server-side state itself and must work even when the caller's
 * access JWT has already expired.
 */
@Service
public class RefreshUseCase {

    private final RefreshTokenService refreshTokenService;

    public RefreshUseCase(RefreshTokenService refreshTokenService) {
        this.refreshTokenService = refreshTokenService;
    }

    public TokenPair execute(RefreshCommand command) {
        return refreshTokenService.rotate(command.rawRefreshToken());
    }
}
