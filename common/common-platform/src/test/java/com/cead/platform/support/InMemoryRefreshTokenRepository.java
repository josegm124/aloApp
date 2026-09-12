package com.cead.platform.support;

import com.cead.platform.domain.token.RefreshToken;
import com.cead.platform.domain.token.RefreshTokenRepository;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unit-test-only double for {@link RefreshTokenRepository}. Never used in production and never a
 * stand-in for real integration testing - the real implementation is a DynamoDB adapter (F002
 * scope).
 */
public class InMemoryRefreshTokenRepository implements RefreshTokenRepository {

    private final Map<String, RefreshToken> byId = new ConcurrentHashMap<>();

    @Override
    public RefreshToken save(RefreshToken token) {
        byId.put(token.id(), token);
        return token;
    }

    @Override
    public Optional<RefreshToken> findByTokenHash(String tokenHash) {
        return byId.values().stream().filter(t -> t.tokenHash().equals(tokenHash)).findFirst();
    }

    @Override
    public void revokeToken(String tokenId) {
        byId.computeIfPresent(tokenId, (id, token) -> token.revoke());
    }

    @Override
    public void revokeFamily(String familyId) {
        byId.replaceAll((id, token) -> token.familyId().equals(familyId) ? token.revoke() : token);
    }
}
