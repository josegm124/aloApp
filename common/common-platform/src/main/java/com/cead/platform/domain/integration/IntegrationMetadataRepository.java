package com.cead.platform.domain.integration;

import com.cead.platform.domain.user.UserId;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for integration metadata (never secrets). Keyed by (userId, integrationId) - a
 * user may have any number of integration records, one per {@code integrationId}. Single-account
 * providers use {@code integrationId == provider}; multi-account providers mint one
 * {@code integrationId} per connected account (see {@link IntegrationMetadata}).
 */
public interface IntegrationMetadataRepository {

    IntegrationMetadata save(IntegrationMetadata metadata);

    Optional<IntegrationMetadata> find(UserId userId, String integrationId);

    /** All of a user's integrations for one provider - one result for a single-account provider, zero or more for a multi-account provider. */
    List<IntegrationMetadata> listByProvider(UserId userId, String provider);

    void delete(UserId userId, String integrationId);
}
