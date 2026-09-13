package com.cead.platform.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserId;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.CreateTableEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.EnhancedGlobalSecondaryIndex;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughput;

/**
 * Real DynamoDB Local integration test - proves {@link DynamoDbUserRepository} against an actual
 * DynamoDB wire protocol, not just the InMemory double used by F001's unit tests.
 */
@Testcontainers
class DynamoDbUserRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static DynamoDbUserRepository repository;

    @BeforeAll
    static void setUp() {
        String endpoint = "http://" + DYNAMODB_LOCAL.getHost() + ":" + DYNAMODB_LOCAL.getMappedPort(8000);
        DynamoDbClient client =
                DynamoDbClient.builder()
                        .endpointOverride(URI.create(endpoint))
                        .region(Region.US_EAST_1)
                        .credentialsProvider(
                                StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
                        .build();
        DynamoDbEnhancedClient enhancedClient = DynamoDbEnhancedClient.builder().dynamoDbClient(client).build();

        String tableName = "test-users-" + UUID.randomUUID();
        var table = enhancedClient.table(tableName, TableSchema.fromBean(UserItem.class));
        table.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .globalSecondaryIndices(
                                EnhancedGlobalSecondaryIndex.builder()
                                        .indexName(UserItem.EMAIL_INDEX)
                                        .projection(p -> p.projectionType(ProjectionType.ALL))
                                        .provisionedThroughput(ProvisionedThroughput.builder()
                                                .readCapacityUnits(5L)
                                                .writeCapacityUnits(5L)
                                                .build())
                                        .build())
                        .build());

        PlatformAwsProperties properties = new PlatformAwsProperties(null, endpoint, tableName, null, null, null);
        repository = new DynamoDbUserRepository(enhancedClient, properties);
    }

    @Test
    void savesAndLoadsAUserById() {
        UserId id = UserId.generate();
        User user = new User(id, "save-load@example.com", "hash", "Save Load", Instant.now());

        repository.save(user);

        assertThat(repository.findById(id)).contains(user);
    }

    @Test
    void findsAUserByEmail() {
        UserId id = UserId.generate();
        User user = new User(id, "find-by-email@example.com", "hash", "Find Me", Instant.now());
        repository.save(user);

        assertThat(repository.findByEmail("find-by-email@example.com")).contains(user);
        assertThat(repository.existsByEmail("find-by-email@example.com")).isTrue();
        assertThat(repository.existsByEmail("nobody@example.com")).isFalse();
    }

    @Test
    void duplicateEmailAcrossTwoRecordsIsStillDiscoverableByExistsByEmail() {
        // Uniqueness enforcement is RegisterUserUseCase's job (F001), not this repository's - the
        // repository must simply not misbehave if two rows happen to share an email.
        String email = "duplicate@example.com";
        repository.save(new User(UserId.generate(), email, "hash-1", "First", Instant.now()));
        repository.save(new User(UserId.generate(), email, "hash-2", "Second", Instant.now()));

        assertThat(repository.existsByEmail(email)).isTrue();
        assertThat(repository.findByEmail(email)).isPresent();
    }
}
