package com.cead.platform.domain.integration;

import com.cead.platform.domain.user.UserId;
import java.util.Optional;

/**
 * Outbound port for integration metadata (never secrets). Keyed by (userId, provider) - a user
 * may have at most one metadata record per provider.
 */
public interface IntegrationMetadataRepository {

    IntegrationMetadata save(IntegrationMetadata metadata);

    Optional<IntegrationMetadata> find(UserId userId, String provider);
}
