package com.cead.platform.application.setup;

import java.time.Instant;

/**
 * {@code provider} is returned normalized (uppercase) so callers can build a consistent URL path
 * segment; {@code rawToken} exists only here and in the URL the caller builds from it - never
 * persisted (Stage 4 B2/B8: "raw token not persisted").
 */
public record SetupSessionCreated(String provider, String rawToken, Instant expiresAt) {}
