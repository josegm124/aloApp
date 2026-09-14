package com.cead.platform.support;

import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.setup.SetupSessionRepository;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Unit-test-only double. Never used in production. Mirrors the real repository's expiry/single-use semantics exactly. */
public class InMemorySetupSessionRepository implements SetupSessionRepository {

    private final Map<String, SetupSession> byTokenHash = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemorySetupSessionRepository(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void save(SetupSession session) {
        byTokenHash.put(session.tokenHash(), session);
    }

    @Override
    public Optional<SetupSession> peek(String tokenHash) {
        return notExpired(byTokenHash.get(tokenHash));
    }

    @Override
    public Optional<SetupSession> consume(String tokenHash) {
        return notExpired(byTokenHash.remove(tokenHash));
    }

    private Optional<SetupSession> notExpired(SetupSession session) {
        if (session == null || session.expiresAt().isBefore(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(session);
    }
}
