package com.cead.gmail.support;

import com.cead.gmail.application.port.OAuthStateRepository;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryOAuthStateRepository implements OAuthStateRepository {

    private record Entry(UserId userId, Instant expiresAt) {}

    private final Map<String, Entry> byState = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryOAuthStateRepository(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void save(String state, UserId userId, Instant expiresAt) {
        byState.put(state, new Entry(userId, expiresAt));
    }

    @Override
    public Optional<UserId> consume(String state) {
        Entry entry = byState.remove(state);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.expiresAt().isBefore(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(entry.userId());
    }
}
