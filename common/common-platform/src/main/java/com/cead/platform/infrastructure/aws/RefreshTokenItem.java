package com.cead.platform.infrastructure.aws;

import java.time.Instant;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

/**
 * DynamoDB Enhanced Client mapping for the RefreshTokens table. Two GSIs mirror this port's two
 * real access patterns: looking a token up by its hash ({@code findByTokenHash}), and revoking
 * every token in a family at once ({@code revokeFamily}).
 */
@DynamoDbBean
public class RefreshTokenItem {

    public static final String TOKEN_HASH_INDEX = "token-hash-index";
    public static final String FAMILY_INDEX = "family-index";

    private String id;
    private String userId;
    private String familyId;
    private String tokenHash;
    private Instant issuedAt;
    private Instant expiresAt;
    private boolean revoked;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = FAMILY_INDEX)
    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = TOKEN_HASH_INDEX)
    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public void setIssuedAt(Instant issuedAt) {
        this.issuedAt = issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public boolean isRevoked() {
        return revoked;
    }

    public void setRevoked(boolean revoked) {
        this.revoked = revoked;
    }
}
