package com.cead.platform.domain.user;

import java.util.Optional;

/**
 * Outbound port for user persistence. Per this module's confirmed repository pattern, this port
 * has exactly two implementations: an {@code InMemoryUserRepository} (unit tests only, never
 * production) and a {@code DynamoDbUserRepository} (the real implementation - F002 scope, not yet
 * built as of F001). Application code depends only on this interface.
 */
public interface UserRepository {

    Optional<User> findByEmail(String email);

    Optional<User> findById(UserId id);

    boolean existsByEmail(String email);

    User save(User user);
}
