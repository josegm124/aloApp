package com.cead.platform.infrastructure.billing;

import java.util.Set;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;

/** Partition key {@code userId} only - one Stripe Subscription per aloApp user (V1). */
@DynamoDbBean
public class SubscriptionRecordItem {

    private String userId;
    private String stripeCustomerId;
    private String stripeSubscriptionId;
    private String status;
    private Set<String> products;
    private Long currentPeriodEndEpochSecond;
    private String updatedAt;

    @DynamoDbPartitionKey
    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getStripeCustomerId() {
        return stripeCustomerId;
    }

    public void setStripeCustomerId(String stripeCustomerId) {
        this.stripeCustomerId = stripeCustomerId;
    }

    public String getStripeSubscriptionId() {
        return stripeSubscriptionId;
    }

    public void setStripeSubscriptionId(String stripeSubscriptionId) {
        this.stripeSubscriptionId = stripeSubscriptionId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Set<String> getProducts() {
        return products;
    }

    public void setProducts(Set<String> products) {
        this.products = products;
    }

    public Long getCurrentPeriodEndEpochSecond() {
        return currentPeriodEndEpochSecond;
    }

    public void setCurrentPeriodEndEpochSecond(Long currentPeriodEndEpochSecond) {
        this.currentPeriodEndEpochSecond = currentPeriodEndEpochSecond;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }
}
