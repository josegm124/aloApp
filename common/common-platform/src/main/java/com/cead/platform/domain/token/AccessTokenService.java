package com.cead.platform.domain.token;

import com.cead.platform.domain.user.UserId;

/**
 * Outbound port for short-lived access tokens: 15-minute JWTs carrying only {@code sub}/
 * {@code iat}/{@code exp} (D1, final). This is the reusable validation entry point F002's Lambda
 * Authorizer wraps - it never needs to be re-implemented per product domain.
 */
public interface AccessTokenService {

    String issue(UserId userId);

    /**
     * @throws InvalidAccessTokenException if the token is expired, malformed, or fails signature
     *     verification
     */
    AccessTokenClaims validate(String jwt);
}
