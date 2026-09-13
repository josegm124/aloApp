package com.cead.gmail.application;

import com.cead.gmail.domain.GoogleOAuthTokens;
import com.google.gson.Gson;
import java.time.Instant;

/**
 * The exact JSON shape stored in Secrets Manager for one connected Gmail account. {@code Instant}
 * has no default Gson adapter, so the wire shape uses a plain epoch-millisecond field instead of
 * pulling in a custom type adapter for one field.
 *
 * <p>Public (not package-private) so gmail-service's Lambda handler tests can construct a valid
 * secret blob directly, without duplicating this wire format or reaching into private state.
 */
public final class GoogleOAuthTokensCodec {

    private static final Gson GSON = new Gson();

    private GoogleOAuthTokensCodec() {}

    private record Wire(String accessToken, String refreshToken, long accessTokenExpiresAtEpochMilli) {}

    public static String serialize(GoogleOAuthTokens tokens) {
        return GSON.toJson(
                new Wire(tokens.accessToken(), tokens.refreshToken(), tokens.accessTokenExpiresAt().toEpochMilli()));
    }

    public static GoogleOAuthTokens deserialize(String json) {
        Wire wire = GSON.fromJson(json, Wire.class);
        return new GoogleOAuthTokens(
                wire.accessToken(), wire.refreshToken(), Instant.ofEpochMilli(wire.accessTokenExpiresAtEpochMilli()));
    }
}
