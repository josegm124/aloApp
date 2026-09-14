package com.cead.platform.domain.setup;

import com.cead.platform.domain.user.UserId;
import java.time.Instant;

/**
 * A short-lived, single-use credential-onboarding handoff (Stage 4 B1/B2): lets an authenticated
 * MCP/API caller mint a link that hands off to an unauthenticated browser page, without ever
 * putting the caller's JWT (or the provider credential itself) in that browser flow. Looked up
 * purely by {@code tokenHash} - {@link #userId()} and {@link #provider()} are the identity/scope
 * this token was minted for, established once at creation and never re-derived from anything the
 * browser submits.
 */
public record SetupSession(String tokenHash, UserId userId, String provider, Instant expiresAt) {}
