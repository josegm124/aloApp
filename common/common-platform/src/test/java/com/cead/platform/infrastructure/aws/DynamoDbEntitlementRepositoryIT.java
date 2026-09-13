package com.cead.platform.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import java.net.URI;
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
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.CreateTableEnhancedRequest;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/** Real DynamoDB Local integration test for {@link DynamoDbEntitlementRepository}. */
@Testcontainers
class DynamoDbEntitlementRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static DynamoDbTable<EntitlementItem> rawTable;
    private static DynamoDbEntitlementRepository repository;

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

        String tableName = "test-entitlements-" + UUID.randomUUID();
        rawTable = enhancedClient.table(tableName, TableSchema.fromBean(EntitlementItem.class));
        rawTable.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .build());

        repository = new DynamoDbEntitlementRepository(enhancedClient, new PlatformCatalogAwsProperties(tableName, null, null));
    }

    private static void seed(Entitlement entitlement) {
        EntitlementItem item = new EntitlementItem();
        item.setUserId(entitlement.userId().value());
        item.setProduct(entitlement.product());
        item.setStatus(entitlement.status().name());
        rawTable.putItem(item);
    }

    @Test
    void activeEntitlementIsAllowed() {
        UserId userId = UserId.generate();
        seed(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));

        assertThat(repository.find(userId, "MAILCHIMP"))
                .get()
                .extracting(Entitlement::status)
                .isEqualTo(EntitlementStatus.ACTIVE);
    }

    @Test
    void missingEntitlementIsEmpty() {
        assertThat(repository.find(UserId.generate(), "MAILCHIMP")).isEmpty();
    }

    @Test
    void inactiveEntitlementIsReturnedAsInactive() {
        UserId userId = UserId.generate();
        seed(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.INACTIVE));

        assertThat(repository.find(userId, "MAILCHIMP"))
                .get()
                .extracting(Entitlement::status)
                .isEqualTo(EntitlementStatus.INACTIVE);
    }

    @Test
    void anotherUsersEntitlementIsNotReturned() {
        UserId owner = UserId.generate();
        UserId intruder = UserId.generate();
        seed(new Entitlement(owner, "MAILCHIMP", EntitlementStatus.ACTIVE));

        assertThat(repository.find(intruder, "MAILCHIMP")).isEmpty();
    }
}
