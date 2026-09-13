package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;

/**
 * Real {@link IntegrationMetadataRepository} implementation. Partition key {@code userId} + sort
 * key {@code integrationId} gives per-connection isolation without a GSI; {@code listByProvider}
 * uses the {@code provider-index} GSI. Stores {@code secretRef} only - never a secret value (see
 * {@link com.cead.platform.domain.secret.SecretStore}).
 */
@Repository
public class DynamoDbIntegrationMetadataRepository implements IntegrationMetadataRepository {

    private final DynamoDbTable<IntegrationItem> table;
    private final DynamoDbIndex<IntegrationItem> providerIndex;

    public DynamoDbIntegrationMetadataRepository(
            DynamoDbEnhancedClient enhancedClient, PlatformAwsProperties properties) {
        this.table =
                enhancedClient.table(properties.integrationsTableName(), TableSchema.fromBean(IntegrationItem.class));
        this.providerIndex = table.index(IntegrationItem.PROVIDER_INDEX);
    }

    @Override
    public IntegrationMetadata save(IntegrationMetadata metadata) {
        table.putItem(toItem(metadata));
        return metadata;
    }

    @Override
    public Optional<IntegrationMetadata> find(UserId userId, String integrationId) {
        return Optional.ofNullable(
                        table.getItem(Key.builder().partitionValue(userId.value()).sortValue(integrationId).build()))
                .map(DynamoDbIntegrationMetadataRepository::toDomain);
    }

    @Override
    public List<IntegrationMetadata> listByProvider(UserId userId, String provider) {
        return providerIndex
                .query(QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(userId.value()).sortValue(provider).build()))
                .stream()
                .flatMap(page -> page.items().stream())
                .map(DynamoDbIntegrationMetadataRepository::toDomain)
                .toList();
    }

    @Override
    public void delete(UserId userId, String integrationId) {
        table.deleteItem(Key.builder().partitionValue(userId.value()).sortValue(integrationId).build());
    }

    private static IntegrationItem toItem(IntegrationMetadata metadata) {
        IntegrationItem item = new IntegrationItem();
        item.setUserId(metadata.userId().value());
        item.setIntegrationId(metadata.integrationId());
        item.setProvider(metadata.provider());
        item.setAccountIdentifier(metadata.accountIdentifier());
        item.setSecretRef(metadata.secretRef());
        item.setStatus(metadata.status().name());
        return item;
    }

    private static IntegrationMetadata toDomain(IntegrationItem item) {
        return new IntegrationMetadata(
                new UserId(item.getUserId()),
                item.getIntegrationId(),
                item.getProvider(),
                item.getAccountIdentifier(),
                item.getSecretRef(),
                IntegrationStatus.valueOf(item.getStatus()));
    }
}
