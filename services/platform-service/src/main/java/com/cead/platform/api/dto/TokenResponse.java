package com.cead.platform.api.dto;

import com.cead.platform.application.auth.TokenPair;
import java.time.Instant;

public record TokenResponse(
        String accessToken, Instant accessTokenExpiresAt, String refreshToken, Instant refreshTokenExpiresAt) {

    public static TokenResponse from(TokenPair pair) {
        return new TokenResponse(
                pair.accessToken(), pair.accessTokenExpiresAt(), pair.refreshToken(), pair.refreshTokenExpiresAt());
    }
}
