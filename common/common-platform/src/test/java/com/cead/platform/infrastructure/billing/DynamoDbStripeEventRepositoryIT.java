package com.cead.platform.infrastructure.billing;

import static org.assertj.core.api.Assertions.assertThat;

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
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/** Real DynamoDB Local integration test for {@link DynamoDbStripeEventRepository} - proves the atomic-claim guarantee against a real table, not just an in-memory double. */
@Testcontainers
class DynamoDbStripeEventRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static DynamoDbStripeEventRepository repository;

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

        String tableName = "test-stripe-events-" + UUID.randomUUID();
        var table = enhancedClient.table(tableName, TableSchema.fromBean(StripeEventItem.class));
        table.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .build());

        repository = new DynamoDbStripeEventRepository(enhancedClient, tableName);
    }

    @Test
    void firstClaimSucceedsSecondClaimOfTheSameEventIdFails() {
        String eventId = "evt_" + UUID.randomUUID();

        assertThat(repository.claim(eventId, Instant.now().plusSeconds(600))).isTrue();
        assertThat(repository.claim(eventId, Instant.now().plusSeconds(600))).isFalse();
    }

    @Test
    void differentEventIdsClaimIndependently() {
        assertThat(repository.claim("evt_a_" + UUID.randomUUID(), Instant.now().plusSeconds(600))).isTrue();
        assertThat(repository.claim("evt_b_" + UUID.randomUUID(), Instant.now().plusSeconds(600))).isTrue();
    }

    @Test
    void concurrentDuplicateDeliveriesOnlyOneWins() throws InterruptedException {
        String eventId = "evt_concurrent_" + UUID.randomUUID();
        int attempts = 10;
        java.util.concurrent.atomic.AtomicInteger successCount = new java.util.concurrent.atomic.AtomicInteger();
        Thread[] threads = new Thread[attempts];
        for (int i = 0; i < attempts; i++) {
            threads[i] = new Thread(() -> {
                if (repository.claim(eventId, Instant.now().plusSeconds(600))) {
                    successCount.incrementAndGet();
                }
            });
        }
        for (Thread t : threads) t.start();
        for (Thread t : threads) t.join();

        assertThat(successCount.get()).isEqualTo(1); // exactly one of the concurrent "duplicate deliveries" wins the claim
    }
}
