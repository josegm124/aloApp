package com.cead.gmail.infrastructure.aws;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;

/**
 * Partition key {@code state} only - no sort key needed, one row per in-flight connect attempt.
 * {@code expiresAtEpochSecond} doubles as the table's native DynamoDB TTL attribute (best-effort,
 * can lag) and an application-level expiry check enforced on every {@code consume} regardless.
 */
@DynamoDbBean
public class OAuthStateItem {

    private String state;
    private String userId;
    private long expiresAtEpochSecond;

    @DynamoDbPartitionKey
    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public long getExpiresAtEpochSecond() {
        return expiresAtEpochSecond;
    }

    public void setExpiresAtEpochSecond(long expiresAtEpochSecond) {
        this.expiresAtEpochSecond = expiresAtEpochSecond;
    }
}
