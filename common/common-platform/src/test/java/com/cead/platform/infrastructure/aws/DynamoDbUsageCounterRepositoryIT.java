package com.cead.platform.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.domain.user.UserId;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughput;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;

/** Real DynamoDB Local integration test for {@link DynamoDbUsageCounterRepository}. */
@Testcontainers
class DynamoDbUsageCounterRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static DynamoDbUsageCounterRepository repository;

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

        String tableName = "test-usage-" + UUID.randomUUID();
        client.createTable(
                CreateTableRequest.builder()
                        .tableName(tableName)
                        .attributeDefinitions(
                                AttributeDefinition.builder()
                                        .attributeName("userId")
                                        .attributeType(ScalarAttributeType.S)
                                        .build(),
                                AttributeDefinition.builder()
                                        .attributeName("productPeriod")
                                        .attributeType(ScalarAttributeType.S)
                                        .build())
                        .keySchema(
                                KeySchemaElement.builder().attributeName("userId").keyType(KeyType.HASH).build(),
                                KeySchemaElement.builder()
                                        .attributeName("productPeriod")
                                        .keyType(KeyType.RANGE)
                                        .build())
                        .provisionedThroughput(
                                ProvisionedThroughput.builder().readCapacityUnits(5L).writeCapacityUnits(5L).build())
                        .build());

        repository = new DynamoDbUsageCounterRepository(client, new PlatformCatalogAwsProperties(null, tableName, null));
    }

    @Test
    void unusedCounterStartsAtZero() {
        assertThat(repository.getUsed(UserId.generate(), "MAILCHIMP", "2026-09")).isZero();
    }

    @Test
    void reserveReturnsTheRunningTotal() {
        UserId userId = UserId.generate();

        assertThat(repository.reserve(userId, "MAILCHIMP", "2026-09", 100)).isEqualTo(1);
        assertThat(repository.reserve(userId, "MAILCHIMP", "2026-09", 100)).isEqualTo(2);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09")).isEqualTo(2);
    }

    @Test
    void reserveBlocksAtTheLimitAndWritesNothing() {
        UserId userId = UserId.generate();
        repository.reserve(userId, "MAILCHIMP", "2026-09-limit", 1);

        assertThatThrownBy(() -> repository.reserve(userId, "MAILCHIMP", "2026-09-limit", 1))
                .isInstanceOf(UsageLimitExceededException.class);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09-limit")).isEqualTo(1);
    }

    @Test
    void releaseGivesBackAReservedUnit() {
        UserId userId = UserId.generate();
        repository.reserve(userId, "MAILCHIMP", "2026-09-release", 5);

        repository.release(userId, "MAILCHIMP", "2026-09-release");

        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09-release")).isZero();
    }

    @Test
    void releaseIsANoOpAtZero_neverThrows() {
        UserId userId = UserId.generate();

        repository.release(userId, "MAILCHIMP", "2026-09-never-reserved");

        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09-never-reserved")).isZero();
    }

    @Test
    void countersAreIndependentPerProductAndPeriod() {
        UserId userId = UserId.generate();

        repository.reserve(userId, "MAILCHIMP", "2026-09-iso", 100);
        repository.reserve(userId, "LUSHA", "2026-09-iso", 100);
        repository.reserve(userId, "MAILCHIMP", "2026-10-iso", 100);

        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09-iso")).isEqualTo(1);
        assertThat(repository.getUsed(userId, "LUSHA", "2026-09-iso")).isEqualTo(1);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-10-iso")).isEqualTo(1);
    }

    @Test
    void reserveIsAtomicUnderConcurrentCallsWithNoLimit() throws InterruptedException {
        UserId userId = UserId.generate();
        int threads = 20;
        List<Thread> workers =
                java.util.stream.IntStream.range(0, threads)
                        .mapToObj(i -> new Thread(() -> repository.reserve(userId, "MAILCHIMP", "2026-11", 1000)))
                        .toList();
        workers.forEach(Thread::start);
        for (Thread t : workers) {
            t.join();
        }

        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-11")).isEqualTo(threads);
    }

    /**
     * The concrete concurrency guarantee F004A exists for: many concurrent reservations racing
     * against a tight limit must never collectively push {@code used} past that limit - DynamoDB's
     * conditional write is the actual atomic gate, not a caller-side read-then-decide step.
     */
    @Test
    void reserveNeverExceedsTheLimitUnderConcurrentContention() throws Exception {
        UserId userId = UserId.generate();
        long limit = 10;
        int attempts = 50;
        ExecutorService pool = Executors.newFixedThreadPool(20);
        try {
            AtomicInteger accepted = new AtomicInteger();
            AtomicInteger rejected = new AtomicInteger();
            List<Callable<Void>> tasks =
                    java.util.stream.IntStream.range(0, attempts)
                            .<Callable<Void>>mapToObj(
                                    i ->
                                            () -> {
                                                try {
                                                    repository.reserve(userId, "MAILCHIMP", "2026-12-contention", limit);
                                                    accepted.incrementAndGet();
                                                } catch (UsageLimitExceededException e) {
                                                    rejected.incrementAndGet();
                                                }
                                                return null;
                                            })
                            .toList();
            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> f : futures) {
                f.get();
            }

            assertThat(accepted.get()).isEqualTo(limit);
            assertThat(rejected.get()).isEqualTo(attempts - limit);
            assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-12-contention")).isEqualTo(limit);
        } finally {
            pool.shutdown();
        }
    }
}
