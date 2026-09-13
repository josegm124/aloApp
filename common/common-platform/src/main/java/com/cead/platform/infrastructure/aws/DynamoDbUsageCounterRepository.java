package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.usage.UsageCounterRepository;
import com.cead.platform.domain.user.UserId;
import java.util.Map;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;

/**
 * Real {@link UsageCounterRepository}. Uses the low-level {@link DynamoDbClient} directly rather
 * than the Enhanced Client's table abstraction, because a true atomic counter needs DynamoDB's
 * native {@code SET used = if_not_exists(used, :zero) + :incr} update expression - the Enhanced
 * Client's higher-level API does not expose this. Partition key {@code userId}, sort key
 * {@code productPeriod} (e.g. {@code "MAILCHIMP#2026-09"}) - one row per product per period,
 * independent counters by construction, no cron reset needed (a new period is just a key nobody
 * has written yet).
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
    public long getUsed(UserId userId, String product, String period) {
        GetItemResponse response =
                client.getItem(GetItemRequest.builder().tableName(tableName).key(key(userId, product, period)).build());
        if (!response.hasItem()) {
            return 0L;
        }
        AttributeValue used = response.item().get("used");
        return used == null ? 0L : Long.parseLong(used.n());
    }

    @Override
    public long incrementAndGet(UserId userId, String product, String period) {
        UpdateItemResponse response =
                client.updateItem(
                        UpdateItemRequest.builder()
                                .tableName(tableName)
                                .key(key(userId, product, period))
                                .updateExpression("SET used = if_not_exists(used, :zero) + :incr")
                                .expressionAttributeValues(
                                        Map.of(
                                                ":zero", AttributeValue.fromN("0"),
                                                ":incr", AttributeValue.fromN("1")))
                                .returnValues(ReturnValue.UPDATED_NEW)
                                .build());
        return Long.parseLong(response.attributes().get("used").n());
    }

    private Map<String, AttributeValue> key(UserId userId, String product, String period) {
        return Map.of(
                "userId", AttributeValue.fromS(userId.value()),
                "productPeriod", AttributeValue.fromS(product + "#" + period));
    }
}
