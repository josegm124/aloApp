package com.cead.platform.domain.token;

import com.cead.platform.domain.user.UserId;
import java.time.Instant;

/**
 * The result of validating an access JWT. Exposes at minimum {@code userId} - this is what an
 * API Gateway Lambda Authorizer (F002) forwards to a product Lambda as the authenticated
 * principal. Never carries entitlement, subscription, or any other authoritative state - those
 * stay downstream application responsibilities.
 */
public record AccessTokenClaims(UserId userId, Instant issuedAt, Instant expiresAt) {}
