package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementRepository;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

@Repository
public class DynamoDbEntitlementRepository implements EntitlementRepository {

    private final DynamoDbTable<EntitlementItem> table;

    public DynamoDbEntitlementRepository(DynamoDbEnhancedClient enhancedClient, PlatformCatalogAwsProperties properties) {
        this.table = enhancedClient.table(properties.entitlementsTableName(), TableSchema.fromBean(EntitlementItem.class));
    }

    @Override
    public Optional<Entitlement> find(UserId userId, String product) {
        return Optional.ofNullable(
                        table.getItem(Key.builder().partitionValue(userId.value()).sortValue(product).build()))
                .map(item -> new Entitlement(userId, item.getProduct(), EntitlementStatus.valueOf(item.getStatus())));
    }

    @Override
    public void save(Entitlement entitlement) {
        EntitlementItem item = new EntitlementItem();
        item.setUserId(entitlement.userId().value());
        item.setProduct(entitlement.product());
        item.setStatus(entitlement.status().name());
        table.putItem(item);
    }
}
