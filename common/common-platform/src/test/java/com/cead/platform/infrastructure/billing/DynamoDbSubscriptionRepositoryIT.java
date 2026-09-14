package com.cead.platform.infrastructure.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.user.UserId;
import java.net.URI;
import java.time.Instant;
import java.util.Set;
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

/** Real DynamoDB Local integration test for {@link DynamoDbSubscriptionRepository}. */
@Testcontainers
class DynamoDbSubscriptionRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static DynamoDbSubscriptionRepository repository;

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

        String tableName = "test-subscriptions-" + UUID.randomUUID();
        var table = enhancedClient.table(tableName, TableSchema.fromBean(SubscriptionRecordItem.class));
        table.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .build());

        repository = new DynamoDbSubscriptionRepository(enhancedClient, tableName);
    }

    @Test
    void savedSubscriptionRoundTripsExactly() {
        UserId userId = UserId.generate();
        Subscription subscription =
                new Subscription(
                        userId,
                        "cus_1",
                        "sub_1",
                        SubscriptionStatus.ACTIVE,
                        Set.of("MAILCHIMP", "LUSHA"),
                        Instant.parse("2026-10-01T00:00:00Z"),
                        Instant.parse("2026-09-14T00:00:00Z"));

        repository.save(subscription);

        assertThat(repository.find(userId)).contains(subscription);
    }

    @Test
    void aSubscriptionWithNoProductsYetRoundTripsAsAnEmptySet() {
        UserId userId = UserId.generate();
        Subscription subscription =
                new Subscription(userId, "cus_2", null, SubscriptionStatus.INACTIVE, Set.of(), null, Instant.parse("2026-09-14T00:00:00Z"));

        repository.save(subscription);

        assertThat(repository.find(userId)).contains(subscription);
    }

    @Test
    void anUnknownUserIsEmpty() {
        assertThat(repository.find(UserId.generate())).isEmpty();
    }
}
