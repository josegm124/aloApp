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
    void successRecordIsPersistedAndReadableBackWithNoErrorCode() {
        String userId = UUID.randomUUID().toString();
        String executionId = "exec_" + UUID.randomUUID();
        repository.record(AuditRecord.success(userId, executionId, "MAILCHIMP", "export", Instant.parse("2026-09-15T00:00:00Z"), 42L));

        AuditItem stored = rawTable.getItem(key(userId, executionId));

        assertThat(stored).isNotNull();
        assertThat(stored.getProduct()).isEqualTo("MAILCHIMP");
        assertThat(stored.getAction()).isEqualTo("export");
        assertThat(stored.isSuccess()).isTrue();
        assertThat(stored.getOccurredAt()).isEqualTo("2026-09-15T00:00:00Z");
        assertThat(stored.getErrorCode()).isNull();
        assertThat(stored.getDurationMs()).isEqualTo(42L);
    }

    @Test
    void domainFailureCallIsRecordedWithItsErrorCode() {
        String userId = UUID.randomUUID().toString();
        String executionId = "exec_" + UUID.randomUUID();
        repository.record(
                AuditRecord.failure(userId, executionId, "MAILCHIMP", "import", Instant.parse("2026-09-15T00:00:00Z"), 17L, "ENTITLEMENT_DENIED"));

        AuditItem stored = rawTable.getItem(key(userId, executionId));

        assertThat(stored.isSuccess()).isFalse();
        assertThat(stored.getErrorCode()).isEqualTo("ENTITLEMENT_DENIED");
        assertThat(stored.getDurationMs()).isEqualTo(17L);
    }

    @Test
    void unexpectedFailureCallIsRecordedWithAnInternalErrorCode() {
        String userId = UUID.randomUUID().toString();
        String executionId = "exec_" + UUID.randomUUID();
        repository.record(
                AuditRecord.failure(userId, executionId, "MAILCHIMP", "import", Instant.parse("2026-09-15T00:00:00Z"), 3L, "INTERNAL_ERROR"));

        AuditItem stored = rawTable.getItem(key(userId, executionId));

        assertThat(stored.isSuccess()).isFalse();
        assertThat(stored.getErrorCode()).isEqualTo("INTERNAL_ERROR");
    }

    @Test
    void durationIsPopulatedAndNeverNegative() {
        String userId = UUID.randomUUID().toString();
        String executionId = "exec_" + UUID.randomUUID();
        repository.record(AuditRecord.success(userId, executionId, "MAILCHIMP", "export", Instant.parse("2026-09-15T00:00:00Z"), 0L));

        AuditItem stored = rawTable.getItem(key(userId, executionId));

        assertThat(stored.getDurationMs()).isGreaterThanOrEqualTo(0L);
    }

    @Test
    void backwardCompatibilityAPreExistingRowWithNoErrorCodeOrDurationAttributesReadsBackCleanly() {
        // Simulates a row written before errorCode/durationMs existed - the schemaless table
        // never had those attributes on it, and the enhanced client must not choke reading it.
        String userId = UUID.randomUUID().toString();
        String executionId = "exec_" + UUID.randomUUID();
        AuditItem legacyShapedItem = new AuditItem();
        legacyShapedItem.setUserId(userId);
        legacyShapedItem.setExecutionId(executionId);
        legacyShapedItem.setProduct("MAILCHIMP");
        legacyShapedItem.setAction("export");
        legacyShapedItem.setSuccess(true);
        legacyShapedItem.setOccurredAt("2026-09-01T00:00:00Z");
        // errorCode/durationMs deliberately left unset, as a real historic row would be.
        rawTable.putItem(legacyShapedItem);

        AuditItem stored = rawTable.getItem(key(userId, executionId));

        assertThat(stored).isNotNull();
        assertThat(stored.isSuccess()).isTrue();
        assertThat(stored.getErrorCode()).isNull();
        assertThat(stored.getDurationMs()).isZero();
    }

    private static software.amazon.awssdk.enhanced.dynamodb.Key key(String userId, String executionId) {
        return software.amazon.awssdk.enhanced.dynamodb.Key.builder()
                .partitionValue(userId)
                .sortValue(executionId)
                .build();
    }
}
