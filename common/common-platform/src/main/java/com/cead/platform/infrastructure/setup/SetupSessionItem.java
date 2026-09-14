package com.cead.platform.infrastructure.setup;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;

/**
 * Partition key {@code tokenHash} only - no sort key, one row per in-flight setup handoff.
 * {@code expiresAtEpochSecond} doubles as the table's native DynamoDB TTL attribute (best-effort,
 * can lag) and an application-level expiry check enforced on every {@code peek}/{@code consume}
 * regardless.
 */
@DynamoDbBean
public class SetupSessionItem {

    private String tokenHash;
    private String userId;
    private String provider;
    private long expiresAtEpochSecond;

    @DynamoDbPartitionKey
    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public long getExpiresAtEpochSecond() {
        return expiresAtEpochSecond;
    }

    public void setExpiresAtEpochSecond(long expiresAtEpochSecond) {
        this.expiresAtEpochSecond = expiresAtEpochSecond;
    }
}
