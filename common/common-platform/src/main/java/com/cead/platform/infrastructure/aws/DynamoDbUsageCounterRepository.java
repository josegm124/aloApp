package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.usage.UsageCounterRepository;
import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.domain.user.UserId;
import java.util.Map;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;

/**
 * Real {@link UsageCounterRepository}. Uses the low-level {@link DynamoDbClient} directly rather
 * than the Enhanced Client's table abstraction, because atomic, conditional counter updates need
 * DynamoDB's native update/condition expressions - the Enhanced Client's higher-level API does not
 * expose this. Partition key {@code userId}, sort key {@code productPeriod} (e.g.
 * {@code "MAILCHIMP#2026-09"}) - one row per product per period, independent counters by
 * construction, no cron reset needed (a new period is just a key nobody has written yet).
 *
 * <p>F004A: {@link #reserve} is a single conditional {@code UpdateItem} - {@code used} is only
 * incremented if doing so would not exceed the caller-supplied {@code limit}
 * ({@code attribute_not_exists(used) OR used < :limit}). DynamoDB evaluates and applies a
 * conditional write atomically per item, so concurrent {@code reserve} calls against the same
 * (userId, product, periodId) can never together push {@code used} past {@code limit} - the limit
 * is the actual write-time gate, not a separate read-then-decide step. {@link #release} is the
 * compensating atomic decrement for a reservation whose guarded operation later failed.
 */
@Repository
public class DynamoDbUsageCounterRepository implements UsageCounterRepository {

    private final DynamoDbClient client;
    private final String tableName;

    public DynamoDbUsageCounterRepository(DynamoDbClient client, PlatformCatalogAwsProperties properties) {
        this.client = client;
        this.tableName = properties.usageTableName();
    }

    @Override
    public long getUsed(UserId userId, String product, String periodId) {
        GetItemResponse response =
                client.getItem(GetItemRequest.builder().tableName(tableName).key(key(userId, product, periodId)).build());
        if (!response.hasItem()) {
            return 0L;
        }
        AttributeValue used = response.item().get("used");
        return used == null ? 0L : Long.parseLong(used.n());
    }

    @Override
    public long reserve(UserId userId, String product, String periodId, long limit) {
        try {
            UpdateItemResponse response =
                    client.updateItem(
                            UpdateItemRequest.builder()
                                    .tableName(tableName)
                                    .key(key(userId, product, periodId))
                                    .updateExpression("SET used = if_not_exists(used, :zero) + :incr")
                                    .conditionExpression("attribute_not_exists(used) OR used < :limit")
                                    .expressionAttributeValues(
                                            Map.of(
                                                    ":zero", AttributeValue.fromN("0"),
                                                    ":incr", AttributeValue.fromN("1"),
                                                    ":limit", AttributeValue.fromN(Long.toString(limit))))
                                    .returnValues(ReturnValue.UPDATED_NEW)
                                    .build());
            return Long.parseLong(response.attributes().get("used").n());
        } catch (ConditionalCheckFailedException e) {
            throw new UsageLimitExceededException(product, periodId, limit);
        }
    }

    @Override
    public void release(UserId userId, String product, String periodId) {
        try {
            client.updateItem(
                    UpdateItemRequest.builder()
                            .tableName(tableName)
                            .key(key(userId, product, periodId))
                            .updateExpression("SET used = used - :one")
                            .conditionExpression("attribute_exists(used) AND used > :zero")
                            .expressionAttributeValues(
                                    Map.of(
                                            ":one", AttributeValue.fromN("1"),
                                            ":zero", AttributeValue.fromN("0")))
                            .build());
        } catch (ConditionalCheckFailedException e) {
            // Already at zero, or the item doesn't exist - nothing to release. A compensating
            // action must never throw and mask the failure that triggered it.
        }
    }

    private Map<String, AttributeValue> key(UserId userId, String product, String periodId) {
        return Map.of(
                "userId", AttributeValue.fromS(userId.value()),
                "productPeriod", AttributeValue.fromS(product + "#" + periodId));
    }
}
