package com.cead.platform.domain.user;

import java.time.Instant;

/**
 * A registered aloApp account. {@code passwordHash} is a BCrypt hash - the raw password is never
 * held anywhere past {@link PasswordHasher#hash}.
 */
public record User(UserId id, String email, String passwordHash, String displayName, Instant createdAt) {}
