package com.cead.platform.support;

import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.user.UserId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Unit-test-only double. Never used in production. */
public class InMemoryIntegrationMetadataRepository implements IntegrationMetadataRepository {

    private final Map<String, IntegrationMetadata> byKey = new ConcurrentHashMap<>();

    @Override
    public IntegrationMetadata save(IntegrationMetadata metadata) {
        byKey.put(key(metadata.userId(), metadata.integrationId()), metadata);
        return metadata;
    }

    @Override
    public Optional<IntegrationMetadata> find(UserId userId, String integrationId) {
        return Optional.ofNullable(byKey.get(key(userId, integrationId)));
    }

    @Override
    public List<IntegrationMetadata> listByProvider(UserId userId, String provider) {
        return byKey.values().stream()
                .filter(metadata -> metadata.userId().equals(userId) && metadata.provider().equals(provider))
                .toList();
    }

    @Override
    public void delete(UserId userId, String integrationId) {
        byKey.remove(key(userId, integrationId));
    }

    private String key(UserId userId, String integrationId) {
        return userId.value() + "#" + integrationId;
    }
}
