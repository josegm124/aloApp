package com.cead.gmail.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.gmail.config.GmailAwsProperties;
import com.cead.platform.domain.user.UserId;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/** Real DynamoDB Local integration test for {@link DynamoDbOAuthStateRepository}. */
@Testcontainers
class DynamoDbOAuthStateRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private static DynamoDbOAuthStateRepository repository;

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

        String tableName = "test-oauth-state-" + UUID.randomUUID();
        var table = enhancedClient.table(tableName, TableSchema.fromBean(OAuthStateItem.class));
        table.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .build());

        repository = new DynamoDbOAuthStateRepository(enhancedClient, new GmailAwsProperties(tableName, null, null), CLOCK);
    }

    @Test
    void savedStateResolvesToTheCorrectUserAndIsConsumedOnce() {
        UserId userId = UserId.generate();
        String state = "state-" + UUID.randomUUID();
        repository.save(state, userId, CLOCK.instant().plusSeconds(600));

        assertThat(repository.consume(state)).contains(userId);
        assertThat(repository.consume(state)).isEmpty();
    }

    @Test
    void anExpiredStateIsNotConsumable() {
        UserId userId = UserId.generate();
        String state = "state-" + UUID.randomUUID();
        repository.save(state, userId, CLOCK.instant().minusSeconds(1));

        assertThat(repository.consume(state)).isEmpty();
    }

    @Test
    void anUnknownStateIsEmpty() {
        assertThat(repository.consume("never-saved")).isEmpty();
    }
}
