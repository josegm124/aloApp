package com.cead.platform.support;

import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.user.UserId;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Unit-test-only double. Never used in production. */
public class InMemoryIntegrationMetadataRepository implements IntegrationMetadataRepository {

    private final Map<String, IntegrationMetadata> byKey = new ConcurrentHashMap<>();

    @Override
    public IntegrationMetadata save(IntegrationMetadata metadata) {
        byKey.put(key(metadata.userId(), metadata.provider()), metadata);
        return metadata;
    }

    @Override
    public Optional<IntegrationMetadata> find(UserId userId, String provider) {
        return Optional.ofNullable(byKey.get(key(userId, provider)));
    }

    private String key(UserId userId, String provider) {
        return userId.value() + "#" + provider;
    }
}
