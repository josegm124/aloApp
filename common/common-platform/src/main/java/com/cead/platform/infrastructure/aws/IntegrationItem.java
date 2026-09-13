package com.cead.platform.infrastructure.aws;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSortKey;

/**
 * DynamoDB Enhanced Client mapping for the Integrations table. Partition key {@code userId} + sort
 * key {@code integrationId} gives user isolation and per-connection isolation for free; the
 * {@code provider-index} GSI (partition {@code userId}, sort {@code provider}) supports listing
 * every integration a user has for one provider, single- or multi-account alike. Holds
 * {@code secretRef} only, never a secret value.
 */
@DynamoDbBean
public class IntegrationItem {

    public static final String PROVIDER_INDEX = "provider-index";

    private String userId;
    private String integrationId;
    private String provider;
    private String accountIdentifier;
    private String secretRef;
    private String status;

    @DynamoDbPartitionKey
    @DynamoDbSecondaryPartitionKey(indexNames = PROVIDER_INDEX)
    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    @DynamoDbSortKey
    public String getIntegrationId() {
        return integrationId;
    }

    public void setIntegrationId(String integrationId) {
        this.integrationId = integrationId;
    }

    @DynamoDbSecondarySortKey(indexNames = PROVIDER_INDEX)
    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getAccountIdentifier() {
        return accountIdentifier;
    }

    public void setAccountIdentifier(String accountIdentifier) {
        this.accountIdentifier = accountIdentifier;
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
