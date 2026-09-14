package com.cead.platform.domain.setup;

import java.util.Optional;

/**
 * Outbound port for setup-session storage. Never stores the raw setup token, only
 * {@code tokenHash} (Stage 4 B2) - the raw value exists only in the URL handed to the browser and
 * in the request that later redeems it.
 */
public interface SetupSessionRepository {

    void save(SetupSession session);

    /**
     * Non-destructive lookup (re-checks expiry, never consumes) - safe to call as many times as a
     * browser reloads the setup page before submitting the form.
     */
    Optional<SetupSession> peek(String tokenHash);

    /** Atomically deletes and returns the session if it exists and is not expired - single-use. */
    Optional<SetupSession> consume(String tokenHash);
}
