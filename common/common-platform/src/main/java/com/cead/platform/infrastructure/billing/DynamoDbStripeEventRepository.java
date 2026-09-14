package com.cead.platform.infrastructure.billing;

import com.cead.platform.domain.billing.StripeEventRepository;
import java.time.Instant;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;

/**
 * Real {@link StripeEventRepository}. {@code claim} is a single conditional {@code PutItem} -
 * atomic even under concurrent duplicate webhook deliveries (Stripe retries aggressively on
 * anything but a 2xx response), never a read-then-write race.
 */
public class DynamoDbStripeEventRepository implements StripeEventRepository {

    private final DynamoDbTable<StripeEventItem> table;

    public DynamoDbStripeEventRepository(DynamoDbEnhancedClient enhancedClient, String tableName) {
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(StripeEventItem.class));
    }

    @Override
    public boolean claim(String eventId, Instant expiresAt) {
        StripeEventItem item = new StripeEventItem();
        item.setEventId(eventId);
        item.setExpiresAtEpochSecond(expiresAt.getEpochSecond());
        try {
            table.putItem(
                    PutItemEnhancedRequest.builder(StripeEventItem.class)
                            .item(item)
                            .conditionExpression(Expression.builder().expression("attribute_not_exists(eventId)").build())
                            .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false; // already claimed by an earlier delivery of the same eventId
        }
    }
}
