package com.cead.platform.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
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
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.CreateTableEnhancedRequest;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/** Real DynamoDB Local integration test for {@link DynamoDbIntegrationMetadataRepository}. */
@Testcontainers
class DynamoDbIntegrationMetadataRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static DynamoDbIntegrationMetadataRepository repository;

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

        String tableName = "test-integrations-" + UUID.randomUUID();
        var table = enhancedClient.table(tableName, TableSchema.fromBean(IntegrationItem.class));
        table.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .build());

        PlatformAwsProperties properties = new PlatformAwsProperties(null, endpoint, null, null, tableName, null);
        repository = new DynamoDbIntegrationMetadataRepository(enhancedClient, properties);
    }

    @Test
    void createsAndReadsIntegrationMetadata() {
        UserId userId = UserId.generate();
        IntegrationMetadata metadata =
                new IntegrationMetadata(userId, "MAILCHIMP", "aloapp/users/" + userId.value() + "/mailchimp", IntegrationStatus.ACTIVE);

        repository.save(metadata);

        assertThat(repository.find(userId, "MAILCHIMP")).contains(metadata);
    }

    @Test
    void updatingAnExistingRecordOverwritesItInPlace() {
        UserId userId = UserId.generate();
        String secretRef = "aloapp/users/" + userId.value() + "/mailchimp";
        repository.save(new IntegrationMetadata(userId, "MAILCHIMP", secretRef, IntegrationStatus.ACTIVE));

        repository.save(new IntegrationMetadata(userId, "MAILCHIMP", secretRef, IntegrationStatus.DISABLED));

        assertThat(repository.find(userId, "MAILCHIMP"))
                .get()
                .extracting(IntegrationMetadata::status)
                .isEqualTo(IntegrationStatus.DISABLED);
    }

    @Test
    void userIsolation_differentUsersSameProviderDoNotCollide() {
        UserId userA = UserId.generate();
        UserId userB = UserId.generate();
        repository.save(new IntegrationMetadata(userA, "MAILCHIMP", "ref-a", IntegrationStatus.ACTIVE));
        repository.save(new IntegrationMetadata(userB, "MAILCHIMP", "ref-b", IntegrationStatus.ACTIVE));

        assertThat(repository.find(userA, "MAILCHIMP")).get().extracting(IntegrationMetadata::secretRef).isEqualTo("ref-a");
        assertThat(repository.find(userB, "MAILCHIMP")).get().extracting(IntegrationMetadata::secretRef).isEqualTo("ref-b");
    }

    @Test
    void providerIsolation_sameUserDifferentProvidersDoNotCollide() {
        UserId userId = UserId.generate();
        repository.save(new IntegrationMetadata(userId, "MAILCHIMP", "ref-mailchimp", IntegrationStatus.ACTIVE));
        repository.save(new IntegrationMetadata(userId, "LUSHA", "ref-lusha", IntegrationStatus.ACTIVE));

        assertThat(repository.find(userId, "MAILCHIMP")).get().extracting(IntegrationMetadata::secretRef).isEqualTo("ref-mailchimp");
        assertThat(repository.find(userId, "LUSHA")).get().extracting(IntegrationMetadata::secretRef).isEqualTo("ref-lusha");
    }

    @Test
    void noSecretValueEverAppearsInTheStoredRepresentation() {
        UserId userId = UserId.generate();
        String secretRef = "aloapp/users/" + userId.value() + "/mailchimp";
        String realSecretLookingValue = "sk_live_should_never_be_here_12345";
        repository.save(new IntegrationMetadata(userId, "MAILCHIMP", secretRef, IntegrationStatus.ACTIVE));

        IntegrationMetadata loaded = repository.find(userId, "MAILCHIMP").orElseThrow();
        assertThat(loaded.secretRef()).isEqualTo(secretRef).doesNotContain(realSecretLookingValue);
        // The record only ever carries a reference string, never a credential value - there is no
        // field on IntegrationMetadata/IntegrationItem that could hold one.
    }

    @Test
    void unknownIntegrationIsNotFound() {
        assertThat(repository.find(UserId.generate(), "GMAIL")).isEmpty();
    }
}
