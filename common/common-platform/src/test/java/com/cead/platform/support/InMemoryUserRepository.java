package com.cead.platform.support;

import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.domain.user.UserRepository;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unit-test-only double for {@link UserRepository}. Never used in production and never a stand-in
 * for real integration testing - the real implementation is a DynamoDB adapter (F002 scope).
 */
public class InMemoryUserRepository implements UserRepository {

    private final Map<String, User> byId = new ConcurrentHashMap<>();

    @Override
    public Optional<User> findByEmail(String email) {
        return byId.values().stream().filter(u -> u.email().equals(email)).findFirst();
    }

    @Override
    public Optional<User> findById(UserId id) {
        return Optional.ofNullable(byId.get(id.value()));
    }

    @Override
    public boolean existsByEmail(String email) {
        return findByEmail(email).isPresent();
    }

    @Override
    public User save(User user) {
        byId.put(user.id().value(), user);
        return user;
    }
}
