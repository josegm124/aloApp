package com.cead.platform.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.user.UserId;
import java.net.URI;
import java.util.List;
import java.util.UUID;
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
    void incrementAndGetReturnsTheRunningTotal() {
        UserId userId = UserId.generate();

        assertThat(repository.incrementAndGet(userId, "MAILCHIMP", "2026-09")).isEqualTo(1);
        assertThat(repository.incrementAndGet(userId, "MAILCHIMP", "2026-09")).isEqualTo(2);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09")).isEqualTo(2);
    }

    @Test
    void countersAreIndependentPerProductAndPeriod() {
        UserId userId = UserId.generate();

        repository.incrementAndGet(userId, "MAILCHIMP", "2026-09");
        repository.incrementAndGet(userId, "LUSHA", "2026-09");
        repository.incrementAndGet(userId, "MAILCHIMP", "2026-10");

        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09")).isEqualTo(1);
        assertThat(repository.getUsed(userId, "LUSHA", "2026-09")).isEqualTo(1);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-10")).isEqualTo(1);
    }

    @Test
    void incrementIsAtomicUnderConcurrentCalls() throws InterruptedException {
        UserId userId = UserId.generate();
        int threads = 20;
        List<Thread> workers =
                java.util.stream.IntStream.range(0, threads)
                        .mapToObj(i -> new Thread(() -> repository.incrementAndGet(userId, "MAILCHIMP", "2026-11")))
                        .toList();
        workers.forEach(Thread::start);
        for (Thread t : workers) {
            t.join();
        }

        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-11")).isEqualTo(threads);
    }
}
