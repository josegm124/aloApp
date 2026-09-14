package com.cead.platform.infrastructure.setup;

import com.cead.platform.config.PlatformSetupAwsProperties;
import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.setup.SetupSessionRepository;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

/**
 * Real {@link SetupSessionRepository}. Partition key {@code tokenHash} only - a setup token is
 * looked up exclusively by its own hash, never by userId/provider, so there is no need for a GSI
 * (mirrors {@code DynamoDbOAuthStateRepository}'s state-table shape exactly). Native DynamoDB TTL
 * on {@code expiresAtEpochSecond} is best-effort cleanup only; both {@link #peek} and
 * {@link #consume} re-check expiry themselves regardless, since TTL deletion can lag.
 *
 * <p>Deliberately in its own package, a sibling of {@code infrastructure.aws} rather than inside
 * it: Lusha/Mailchimp/Gmail's Lambda contexts ({@code LushaLambdaContext} etc.) explicitly
 * {@code @ComponentScan} exact package names including {@code infrastructure.aws} - putting this
 * class there would make Spring try to instantiate it inside those (already-frozen, working)
 * Lambda contexts too, requiring {@code PlatformSetupAwsProperties} to be resolvable there for no
 * functional benefit (only platform-service ever calls Stage 4's setup-session use cases). Staying
 * out of every scanned package avoids touching those three frozen files at all.
 *
 * <p>{@code @Qualifier("platformClock")}: this table's TTL is a security-relevant timestamp
 * (single-use token expiry), the same category of value the Clock-ambiguity bug this project
 * already found and fixed (EPCC_PLAN.md §17) requires - never the JVM-default-zone {@code clock}.
 */
@Repository
public class DynamoDbSetupSessionRepository implements SetupSessionRepository {

    private final DynamoDbTable<SetupSessionItem> table;
    private final Clock clock;

    public DynamoDbSetupSessionRepository(
            DynamoDbEnhancedClient enhancedClient,
            PlatformSetupAwsProperties properties,
            @Qualifier("platformClock") Clock clock) {
        this.table = enhancedClient.table(properties.setupSessionsTableName(), TableSchema.fromBean(SetupSessionItem.class));
        this.clock = clock;
    }

    @Override
    public void save(SetupSession session) {
        SetupSessionItem item = new SetupSessionItem();
        item.setTokenHash(session.tokenHash());
        item.setUserId(session.userId().value());
        item.setProvider(session.provider());
        item.setExpiresAtEpochSecond(session.expiresAt().getEpochSecond());
        table.putItem(item);
    }

    @Override
    public Optional<SetupSession> peek(String tokenHash) {
        SetupSessionItem item = table.getItem(Key.builder().partitionValue(tokenHash).build());
        return notExpired(item).map(DynamoDbSetupSessionRepository::toDomain);
    }

    @Override
    public Optional<SetupSession> consume(String tokenHash) {
        SetupSessionItem item = table.deleteItem(Key.builder().partitionValue(tokenHash).build());
        return notExpired(item).map(DynamoDbSetupSessionRepository::toDomain);
    }

    private Optional<SetupSessionItem> notExpired(SetupSessionItem item) {
        if (item == null || item.getExpiresAtEpochSecond() < clock.instant().getEpochSecond()) {
            return Optional.empty();
        }
        return Optional.of(item);
    }

    private static SetupSession toDomain(SetupSessionItem item) {
        return new SetupSession(
                item.getTokenHash(),
                new UserId(item.getUserId()),
                item.getProvider(),
                Instant.ofEpochSecond(item.getExpiresAtEpochSecond()));
    }
}
