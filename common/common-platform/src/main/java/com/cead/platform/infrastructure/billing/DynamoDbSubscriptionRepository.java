package com.cead.platform.infrastructure.billing;

import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.user.UserId;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

public class DynamoDbSubscriptionRepository implements SubscriptionRepository {

    private final DynamoDbTable<SubscriptionRecordItem> table;

    public DynamoDbSubscriptionRepository(DynamoDbEnhancedClient enhancedClient, String tableName) {
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(SubscriptionRecordItem.class));
    }

    @Override
    public void save(Subscription subscription) {
        SubscriptionRecordItem item = new SubscriptionRecordItem();
        item.setUserId(subscription.userId().value());
        item.setStripeCustomerId(subscription.stripeCustomerId());
        item.setStripeSubscriptionId(subscription.stripeSubscriptionId());
        item.setStatus(subscription.status().name());
        // DynamoDB rejects an empty String Set attribute outright - null (attribute omitted) is
        // the correct on-the-wire representation of "no products yet", not an empty set.
        item.setProducts(subscription.products().isEmpty() ? null : subscription.products());
        item.setCurrentPeriodEndEpochSecond(subscription.currentPeriodEnd() == null ? null : subscription.currentPeriodEnd().getEpochSecond());
        item.setUpdatedAt(subscription.updatedAt().toString());
        table.putItem(item);
    }

    @Override
    public Optional<Subscription> find(UserId userId) {
        return Optional.ofNullable(table.getItem(Key.builder().partitionValue(userId.value()).build()))
                .map(DynamoDbSubscriptionRepository::toDomain);
    }

    private static Subscription toDomain(SubscriptionRecordItem item) {
        return new Subscription(
                new UserId(item.getUserId()),
                item.getStripeCustomerId(),
                item.getStripeSubscriptionId(),
                SubscriptionStatus.valueOf(item.getStatus()),
                item.getProducts() == null ? Set.of() : Set.copyOf(item.getProducts()),
                item.getCurrentPeriodEndEpochSecond() == null ? null : Instant.ofEpochSecond(item.getCurrentPeriodEndEpochSecond()),
                Instant.parse(item.getUpdatedAt()));
    }
}
