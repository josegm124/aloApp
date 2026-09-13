package com.cead.platform.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.domain.token.RefreshToken;
import com.cead.platform.domain.user.UserId;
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
import software.amazon.awssdk.enhanced.dynamodb.model.EnhancedGlobalSecondaryIndex;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughput;

/** Real DynamoDB Local integration test for {@link DynamoDbRefreshTokenRepository}. */
@Testcontainers
class DynamoDbRefreshTokenRepositoryIT {

    @Container
    static final GenericContainer<?> DYNAMODB_LOCAL =
            new GenericContainer<>(DockerImageName.parse("amazon/dynamodb-local:latest")).withExposedPorts(8000);

    private static DynamoDbRefreshTokenRepository repository;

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

        String tableName = "test-refresh-tokens-" + UUID.randomUUID();
        var table = enhancedClient.table(tableName, TableSchema.fromBean(RefreshTokenItem.class));
        ProvisionedThroughput throughput =
                ProvisionedThroughput.builder().readCapacityUnits(5L).writeCapacityUnits(5L).build();
        table.createTable(
                CreateTableEnhancedRequest.builder()
                        .provisionedThroughput(p -> p.readCapacityUnits(5L).writeCapacityUnits(5L))
                        .globalSecondaryIndices(
                                EnhancedGlobalSecondaryIndex.builder()
                                        .indexName(RefreshTokenItem.TOKEN_HASH_INDEX)
                                        .projection(p -> p.projectionType(ProjectionType.ALL))
                                        .provisionedThroughput(throughput)
                                        .build(),
                                EnhancedGlobalSecondaryIndex.builder()
                                        .indexName(RefreshTokenItem.FAMILY_INDEX)
                                        .projection(p -> p.projectionType(ProjectionType.ALL))
                                        .provisionedThroughput(throughput)
                                        .build())
                        .build());

        PlatformAwsProperties properties = new PlatformAwsProperties(null, endpoint, null, tableName, null, null);
        repository = new DynamoDbRefreshTokenRepository(enhancedClient, properties);
    }

    private static RefreshToken newToken(UserId userId, String familyId, boolean revoked) {
        Instant now = Instant.now();
        return new RefreshToken(
                UUID.randomUUID().toString(),
                userId,
                familyId,
                "hash-" + UUID.randomUUID(),
                now,
                now.plusSeconds(3600),
                revoked);
    }

    @Test
    void persistsAndFindsATokenByItsHash() {
        RefreshToken token = newToken(UserId.generate(), UUID.randomUUID().toString(), false);

        repository.save(token);

        assertThat(repository.findByTokenHash(token.tokenHash())).contains(token);
    }

    @Test
    void unknownHashIsNotFound() {
        assertThat(repository.findByTokenHash("no-such-hash-" + UUID.randomUUID())).isEmpty();
    }

    @Test
    void rotationPersistsTheRevokedOldTokenAndTheNewToken() {
        UserId userId = UserId.generate();
        String familyId = UUID.randomUUID().toString();
        RefreshToken original = newToken(userId, familyId, false);
        repository.save(original);

        repository.revokeToken(original.id());
        RefreshToken rotated = newToken(userId, familyId, false);
        repository.save(rotated);

        assertThat(repository.findByTokenHash(original.tokenHash())).get().extracting(RefreshToken::revoked).isEqualTo(true);
        assertThat(repository.findByTokenHash(rotated.tokenHash())).get().extracting(RefreshToken::revoked).isEqualTo(false);
    }

    @Test
    void revokeFamilyRevokesEveryTokenInThatFamilyOnly() {
        UserId userId = UserId.generate();
        String familyA = UUID.randomUUID().toString();
        String familyB = UUID.randomUUID().toString();

        RefreshToken familyAToken1 = newToken(userId, familyA, false);
        RefreshToken familyAToken2 = newToken(userId, familyA, false);
        RefreshToken familyBToken = newToken(userId, familyB, false);
        repository.save(familyAToken1);
        repository.save(familyAToken2);
        repository.save(familyBToken);

        repository.revokeFamily(familyA);

        assertThat(repository.findByTokenHash(familyAToken1.tokenHash())).get().extracting(RefreshToken::revoked).isEqualTo(true);
        assertThat(repository.findByTokenHash(familyAToken2.tokenHash())).get().extracting(RefreshToken::revoked).isEqualTo(true);
        // Isolation between two families for the same user: family B is untouched.
        assertThat(repository.findByTokenHash(familyBToken.tokenHash())).get().extracting(RefreshToken::revoked).isEqualTo(false);
    }

    @Test
    void expiredAndRevokedFlagsRoundTripCorrectly() {
        UserId userId = UserId.generate();
        Instant now = Instant.now();
        RefreshToken expired =
                new RefreshToken(
                        UUID.randomUUID().toString(),
                        userId,
                        UUID.randomUUID().toString(),
                        "hash-" + UUID.randomUUID(),
                        now.minusSeconds(7200),
                        now.minusSeconds(3600),
                        false);
        repository.save(expired);

        RefreshToken loaded = repository.findByTokenHash(expired.tokenHash()).orElseThrow();
        assertThat(loaded.expiresAt()).isBefore(now);
        assertThat(loaded.revoked()).isFalse();
    }
}
