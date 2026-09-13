package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

/**
 * Real {@link IntegrationMetadataRepository} implementation. Partition key {@code userId} + sort
 * key {@code provider} gives both user isolation and provider isolation without a GSI. Stores
 * {@code secretRef} only - never a secret value (see {@link com.cead.platform.domain.secret.SecretStore}).
 */
@Repository
public class DynamoDbIntegrationMetadataRepository implements IntegrationMetadataRepository {

    private final DynamoDbTable<IntegrationItem> table;

    public DynamoDbIntegrationMetadataRepository(
            DynamoDbEnhancedClient enhancedClient, PlatformAwsProperties properties) {
        this.table =
                enhancedClient.table(properties.integrationsTableName(), TableSchema.fromBean(IntegrationItem.class));
    }

    @Override
    public IntegrationMetadata save(IntegrationMetadata metadata) {
        table.putItem(toItem(metadata));
        return metadata;
    }

    @Override
    public Optional<IntegrationMetadata> find(UserId userId, String provider) {
        return Optional.ofNullable(
                        table.getItem(Key.builder().partitionValue(userId.value()).sortValue(provider).build()))
                .map(DynamoDbIntegrationMetadataRepository::toDomain);
    }

    private static IntegrationItem toItem(IntegrationMetadata metadata) {
        IntegrationItem item = new IntegrationItem();
        item.setUserId(metadata.userId().value());
        item.setProvider(metadata.provider());
        item.setSecretRef(metadata.secretRef());
        item.setStatus(metadata.status().name());
        return item;
    }

    private static IntegrationMetadata toDomain(IntegrationItem item) {
        return new IntegrationMetadata(
                new UserId(item.getUserId()),
                item.getProvider(),
                item.getSecretRef(),
                IntegrationStatus.valueOf(item.getStatus()));
    }
}
