package com.cead.gmail.infrastructure.aws;

import com.cead.gmail.application.port.OAuthStateRepository;
import com.cead.gmail.config.GmailAwsProperties;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

@Repository
public class DynamoDbOAuthStateRepository implements OAuthStateRepository {

    private final DynamoDbTable<OAuthStateItem> table;
    private final Clock clock;

    public DynamoDbOAuthStateRepository(
            DynamoDbEnhancedClient enhancedClient, GmailAwsProperties properties, Clock clock) {
        this.table = enhancedClient.table(properties.oauthStateTableName(), TableSchema.fromBean(OAuthStateItem.class));
        this.clock = clock;
    }

    @Override
    public void save(String state, UserId userId, Instant expiresAt) {
        OAuthStateItem item = new OAuthStateItem();
        item.setState(state);
        item.setUserId(userId.value());
        item.setExpiresAtEpochSecond(expiresAt.getEpochSecond());
        table.putItem(item);
    }

    @Override
    public Optional<UserId> consume(String state) {
        OAuthStateItem item = table.deleteItem(Key.builder().partitionValue(state).build());
        if (item == null) {
            return Optional.empty();
        }
        // DynamoDB's native TTL deletion is best-effort and can lag - always re-check expiry here
        // regardless of whether the item had already been swept.
        if (item.getExpiresAtEpochSecond() < clock.instant().getEpochSecond()) {
            return Optional.empty();
        }
        return Optional.of(new UserId(item.getUserId()));
    }
}
