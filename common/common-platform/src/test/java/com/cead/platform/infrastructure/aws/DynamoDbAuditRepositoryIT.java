package com.cead.platform.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.audit.AuditRecord;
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
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.CreateTableEnhancedRequest;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/** Real DynamoDB Local integration test for {@link DynamoDbAuditRepository}. */
@Testcontainers
class DynamoDbAuditRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static DynamoDbTable<AuditItem> rawTable;
    private static DynamoDbAuditRepository repository;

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

        String tableName = "test-audit-" + UUID.randomUUID();
        rawTable = enhancedClient.table(tableName, TableSchema.fromBean(AuditItem.class));
        rawTable.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .build());

        repository =
                new DynamoDbAuditRepository(enhancedClient, new PlatformCatalogAwsProperties(null, null, tableName));
    }

    @Test
    void recordIsPersistedAndReadableBack() {
        String userId = UUID.randomUUID().toString();
        String executionId = "exec_" + UUID.randomUUID();
        repository.record(new AuditRecord(userId, executionId, "MAILCHIMP", "export", true, Instant.parse("2026-09-15T00:00:00Z")));

        AuditItem stored = rawTable.getItem(key(userId, executionId));

        assertThat(stored).isNotNull();
        assertThat(stored.getProduct()).isEqualTo("MAILCHIMP");
        assertThat(stored.getAction()).isEqualTo("export");
        assertThat(stored.isSuccess()).isTrue();
        assertThat(stored.getOccurredAt()).isEqualTo("2026-09-15T00:00:00Z");
    }

    @Test
    void failedCallIsAlsoRecorded() {
        String userId = UUID.randomUUID().toString();
        String executionId = "exec_" + UUID.randomUUID();
        repository.record(new AuditRecord(userId, executionId, "MAILCHIMP", "import", false, Instant.parse("2026-09-15T00:00:00Z")));

        AuditItem stored = rawTable.getItem(key(userId, executionId));

        assertThat(stored.isSuccess()).isFalse();
    }

    private static software.amazon.awssdk.enhanced.dynamodb.Key key(String userId, String executionId) {
        return software.amazon.awssdk.enhanced.dynamodb.Key.builder()
                .partitionValue(userId)
                .sortValue(executionId)
                .build();
    }
}
