package com.cead.platform.infrastructure.setup;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.config.PlatformSetupAwsProperties;
import com.cead.platform.domain.setup.SetupSession;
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

/** Real DynamoDB Local integration test for {@link DynamoDbSetupSessionRepository}. */
@Testcontainers
class DynamoDbSetupSessionRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private static DynamoDbSetupSessionRepository repository;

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

        String tableName = "test-setup-sessions-" + UUID.randomUUID();
        var table = enhancedClient.table(tableName, TableSchema.fromBean(SetupSessionItem.class));
        table.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .build());

        repository =
                new DynamoDbSetupSessionRepository(enhancedClient, new PlatformSetupAwsProperties(tableName), CLOCK);
    }

    @Test
    void savedSessionIsPeekableRepeatedlyThenConsumableExactlyOnce() {
        UserId userId = UserId.generate();
        SetupSession session =
                new SetupSession("hash-" + UUID.randomUUID(), userId, "MAILCHIMP", CLOCK.instant().plusSeconds(600));
        repository.save(session);

        assertThat(repository.peek(session.tokenHash())).contains(session);
        assertThat(repository.peek(session.tokenHash())).contains(session); // peek does not consume

        assertThat(repository.consume(session.tokenHash())).contains(session);
        assertThat(repository.peek(session.tokenHash())).isEmpty();
        assertThat(repository.consume(session.tokenHash())).isEmpty();
    }

    @Test
    void anExpiredSessionIsNeitherPeekableNorConsumable() {
        UserId userId = UserId.generate();
        SetupSession session =
                new SetupSession("hash-" + UUID.randomUUID(), userId, "LUSHA", CLOCK.instant().minusSeconds(1));
        repository.save(session);

        assertThat(repository.peek(session.tokenHash())).isEmpty();
        assertThat(repository.consume(session.tokenHash())).isEmpty();
    }

    @Test
    void anUnknownTokenHashIsEmpty() {
        assertThat(repository.peek("never-saved")).isEmpty();
        assertThat(repository.consume("never-saved")).isEmpty();
    }
}
