package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.domain.token.RefreshToken;
import com.cead.platform.domain.token.RefreshTokenRepository;
import com.cead.platform.domain.user.UserId;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;

/**
 * Real {@link RefreshTokenRepository} implementation. {@code revokeFamily} queries the
 * family-index GSI and rewrites every matching item - there is no bulk "update where" in
 * DynamoDB, so this is a query followed by N puts, scoped strictly to that one familyId.
 */
@Repository
public class DynamoDbRefreshTokenRepository implements RefreshTokenRepository {

    private final DynamoDbTable<RefreshTokenItem> table;
    private final DynamoDbIndex<RefreshTokenItem> tokenHashIndex;
    private final DynamoDbIndex<RefreshTokenItem> familyIndex;

    public DynamoDbRefreshTokenRepository(DynamoDbEnhancedClient enhancedClient, PlatformAwsProperties properties) {
        this.table =
                enhancedClient.table(
                        properties.refreshTokensTableName(), TableSchema.fromBean(RefreshTokenItem.class));
        this.tokenHashIndex = table.index(RefreshTokenItem.TOKEN_HASH_INDEX);
        this.familyIndex = table.index(RefreshTokenItem.FAMILY_INDEX);
    }

    @Override
    public RefreshToken save(RefreshToken token) {
        table.putItem(toItem(token));
        return token;
    }

    @Override
    public Optional<RefreshToken> findByTokenHash(String tokenHash) {
        return tokenHashIndex
                .query(QueryConditional.keyEqualTo(Key.builder().partitionValue(tokenHash).build()))
                .stream()
                .flatMap(page -> page.items().stream())
                .findFirst()
                .map(DynamoDbRefreshTokenRepository::toDomain);
    }

    @Override
    public void revokeToken(String tokenId) {
        RefreshTokenItem existing = table.getItem(Key.builder().partitionValue(tokenId).build());
        if (existing != null) {
            existing.setRevoked(true);
            table.putItem(existing);
        }
    }

    @Override
    public void revokeFamily(String familyId) {
        familyIndex
                .query(QueryConditional.keyEqualTo(Key.builder().partitionValue(familyId).build()))
                .stream()
                .flatMap(page -> page.items().stream())
                .forEach(
                        item -> {
                            item.setRevoked(true);
                            table.putItem(item);
                        });
    }

    private static RefreshTokenItem toItem(RefreshToken token) {
        RefreshTokenItem item = new RefreshTokenItem();
        item.setId(token.id());
        item.setUserId(token.userId().value());
        item.setFamilyId(token.familyId());
        item.setTokenHash(token.tokenHash());
        item.setIssuedAt(token.issuedAt());
        item.setExpiresAt(token.expiresAt());
        item.setRevoked(token.revoked());
        return item;
    }

    private static RefreshToken toDomain(RefreshTokenItem item) {
        return new RefreshToken(
                item.getId(),
                new UserId(item.getUserId()),
                item.getFamilyId(),
                item.getTokenHash(),
                item.getIssuedAt(),
                item.getExpiresAt(),
                item.isRevoked());
    }
}
