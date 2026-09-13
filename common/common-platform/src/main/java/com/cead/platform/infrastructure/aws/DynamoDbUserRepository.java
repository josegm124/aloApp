package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.domain.user.UserRepository;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;

/** Real {@link UserRepository} implementation - AWS runtime and DynamoDB Local integration tests. */
@Repository
public class DynamoDbUserRepository implements UserRepository {

    private final DynamoDbTable<UserItem> table;
    private final DynamoDbIndex<UserItem> emailIndex;

    public DynamoDbUserRepository(DynamoDbEnhancedClient enhancedClient, PlatformAwsProperties properties) {
        this.table = enhancedClient.table(properties.usersTableName(), TableSchema.fromBean(UserItem.class));
        this.emailIndex = table.index(UserItem.EMAIL_INDEX);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return emailIndex
                .query(QueryConditional.keyEqualTo(Key.builder().partitionValue(email).build()))
                .stream()
                .flatMap(page -> page.items().stream())
                .findFirst()
                .map(DynamoDbUserRepository::toDomain);
    }

    @Override
    public Optional<User> findById(UserId id) {
        return Optional.ofNullable(table.getItem(Key.builder().partitionValue(id.value()).build()))
                .map(DynamoDbUserRepository::toDomain);
    }

    @Override
    public boolean existsByEmail(String email) {
        return findByEmail(email).isPresent();
    }

    @Override
    public User save(User user) {
        table.putItem(toItem(user));
        return user;
    }

    private static UserItem toItem(User user) {
        UserItem item = new UserItem();
        item.setUserId(user.id().value());
        item.setEmail(user.email());
        item.setPasswordHash(user.passwordHash());
        item.setDisplayName(user.displayName());
        item.setCreatedAt(user.createdAt());
        return item;
    }

    private static User toDomain(UserItem item) {
        return new User(
                new UserId(item.getUserId()),
                item.getEmail(),
                item.getPasswordHash(),
                item.getDisplayName(),
                item.getCreatedAt());
    }
}
