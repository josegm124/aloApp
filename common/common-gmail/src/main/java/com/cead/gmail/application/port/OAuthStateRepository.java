package com.cead.gmail.application.port;

import com.cead.platform.domain.user.UserId;
import java.time.Instant;
import java.util.Optional;

/**
 * Short-lived, single-use correlation between an in-flight OAuth {@code state} value and the
 * aloApp user who started it - lets an unauthenticated Google redirect callback map back to the
 * correct {@code userId} without weakening or bypassing F001's JWT/refresh-token auth model.
 */
public interface OAuthStateRepository {

    void save(String state, UserId userId, Instant expiresAt);

    /** Single-use: a state value that has already been consumed (or never existed, or expired) returns empty. */
    Optional<UserId> consume(String state);
}
