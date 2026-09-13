package com.cead.platform.infrastructure.aws;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSortKey;

/**
 * DynamoDB Enhanced Client mapping for the Integrations table. Partition key {@code userId} +
 * sort key {@code provider} gives user isolation and provider isolation for free - two different
 * users' rows never share a partition, and two providers for the same user never collide. Holds
 * {@code secretRef} only, never a secret value.
 */
@DynamoDbBean
public class IntegrationItem {

    private String userId;
    private String provider;
    private String secretRef;
    private String status;

    @DynamoDbPartitionKey
    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    @DynamoDbSortKey
    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getSecretRef() {
        return secretRef;
    }

    public void setSecretRef(String secretRef) {
        this.secretRef = secretRef;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
