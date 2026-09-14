package com.cead.platform.lambda;

import com.cead.platform.application.auth.LoginUseCase;
import com.cead.platform.application.auth.LogoutUseCase;
import com.cead.platform.application.auth.RefreshTokenService;
import com.cead.platform.application.auth.RefreshUseCase;
import com.cead.platform.application.auth.RegisterUserUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.setup.CompleteIntegrationSetupUseCase;
import com.cead.platform.application.setup.CreateIntegrationSetupSessionUseCase;
import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.config.PlatformSetupAwsProperties;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.integration.IntegrationMetadataRepository;
import com.cead.platform.domain.secret.SecretStore;
import com.cead.platform.domain.setup.SetupSessionRepository;
import com.cead.platform.domain.token.AccessTokenService;
import com.cead.platform.domain.token.RefreshTokenRepository;
import com.cead.platform.domain.user.PasswordHasher;
import com.cead.platform.domain.user.UserRepository;
import com.cead.platform.infrastructure.aws.DynamoDbAuditRepository;
import com.cead.platform.infrastructure.aws.DynamoDbEntitlementRepository;
import com.cead.platform.infrastructure.aws.DynamoDbIntegrationMetadataRepository;
import com.cead.platform.infrastructure.aws.DynamoDbRefreshTokenRepository;
import com.cead.platform.infrastructure.aws.DynamoDbUserRepository;
import com.cead.platform.infrastructure.aws.SecretsManagerSecretStore;
import com.cead.platform.infrastructure.security.BCryptPasswordHasher;
import com.cead.platform.infrastructure.setup.DynamoDbSetupSessionRepository;
import com.cead.platform.infrastructure.token.JwtAccessTokenService;
import com.cead.platform.infrastructure.token.SecureRandomRefreshTokenGenerator;
import com.cead.platform.infrastructure.token.Sha256RefreshTokenHasher;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;

/**
 * Manual dependency wiring for the auth Lambda handlers - deliberately no Spring container here
 * (fast cold start, minimal dependencies). Built once per handler cold start, reused across warm
 * invocations of that same handler instance. All configuration comes from Lambda environment
 * variables (F002 §7 - nothing hardcoded); {@code AWS_REGION} is the reserved variable the Lambda
 * runtime sets automatically.
 */
final class PlatformDependencies {

    final RegisterUserUseCase registerUserUseCase;
    final LoginUseCase loginUseCase;
    final RefreshUseCase refreshUseCase;
    final LogoutUseCase logoutUseCase;
    final AccessTokenService accessTokenService;
    final CreateIntegrationSetupSessionUseCase createIntegrationSetupSessionUseCase;
    final CompleteIntegrationSetupUseCase completeIntegrationSetupUseCase;
    final SetupSessionRepository setupSessionRepository;
    final EntitlementChecker entitlementChecker;
    final AuditRepository auditRepository;

    PlatformDependencies() {
        PlatformAwsProperties awsProperties =
                new PlatformAwsProperties(
                        System.getenv("AWS_REGION"),
                        System.getenv("DYNAMODB_ENDPOINT_OVERRIDE"),
                        System.getenv("USERS_TABLE_NAME"),
                        System.getenv("REFRESH_TOKENS_TABLE_NAME"),
                        System.getenv("INTEGRATIONS_TABLE_NAME"),
                        System.getenv("SECRET_NAME_PREFIX"));

        DynamoDbClientBuilder dynamoBuilder = DynamoDbClient.builder().region(Region.of(awsProperties.region()));
        if (awsProperties.dynamoDbEndpointOverride() != null && !awsProperties.dynamoDbEndpointOverride().isBlank()) {
            dynamoBuilder.endpointOverride(URI.create(awsProperties.dynamoDbEndpointOverride()));
        }
        DynamoDbEnhancedClient enhancedClient =
                DynamoDbEnhancedClient.builder().dynamoDbClient(dynamoBuilder.build()).build();

        UserRepository userRepository = new DynamoDbUserRepository(enhancedClient, awsProperties);
        RefreshTokenRepository refreshTokenRepository =
                new DynamoDbRefreshTokenRepository(enhancedClient, awsProperties);
        PasswordHasher passwordHasher = new BCryptPasswordHasher();

        PlatformAuthProperties authProperties =
                new PlatformAuthProperties(
                        parseDuration(System.getenv("ACCESS_TOKEN_TTL"), Duration.ofMinutes(15)),
                        parseDuration(System.getenv("REFRESH_TOKEN_TTL"), Duration.ofDays(30)),
                        resolveJwtSigningKey(awsProperties.region()));

        Clock clock = Clock.systemUTC();
        this.accessTokenService = new JwtAccessTokenService(clock, authProperties);
        RefreshTokenService refreshTokenService =
                new RefreshTokenService(
                        refreshTokenRepository,
                        new SecureRandomRefreshTokenGenerator(),
                        new Sha256RefreshTokenHasher(),
                        accessTokenService,
                        clock,
                        authProperties);

        this.registerUserUseCase = new RegisterUserUseCase(userRepository, passwordHasher, clock);
        this.loginUseCase = new LoginUseCase(userRepository, passwordHasher, refreshTokenService);
        this.refreshUseCase = new RefreshUseCase(refreshTokenService);
        this.logoutUseCase = new LogoutUseCase(refreshTokenService);

        // Stage 4: credential onboarding. clock above is already Clock.systemUTC() - the same
        // "security-relevant timestamps use UTC, never JVM-default-zone" rule this project's own
        // Clock-ambiguity bug (EPCC_PLAN.md §17) established, satisfied here without a second bean.
        PlatformCatalogAwsProperties catalogProperties =
                new PlatformCatalogAwsProperties(
                        System.getenv("ENTITLEMENTS_TABLE_NAME"), null, System.getenv("AUDIT_TABLE_NAME"));
        PlatformSetupAwsProperties setupProperties = new PlatformSetupAwsProperties(System.getenv("SETUP_SESSIONS_TABLE_NAME"));

        IntegrationMetadataRepository integrationMetadataRepository =
                new DynamoDbIntegrationMetadataRepository(enhancedClient, awsProperties);
        SecretStore secretStore = new SecretsManagerSecretStore(SecretsManagerClient.builder().region(Region.of(awsProperties.region())).build());
        this.entitlementChecker = new EntitlementChecker(new DynamoDbEntitlementRepository(enhancedClient, catalogProperties));
        this.auditRepository = new DynamoDbAuditRepository(enhancedClient, catalogProperties);
        this.setupSessionRepository = new DynamoDbSetupSessionRepository(enhancedClient, setupProperties, clock);

        this.createIntegrationSetupSessionUseCase =
                new CreateIntegrationSetupSessionUseCase(setupSessionRepository, entitlementChecker, clock);
        this.completeIntegrationSetupUseCase =
                new CompleteIntegrationSetupUseCase(setupSessionRepository, integrationMetadataRepository, secretStore);
    }

    private static String resolveJwtSigningKey(String region) {
        String secretRef = System.getenv("JWT_SIGNING_KEY_SECRET_REF");
        if (secretRef != null && !secretRef.isBlank()) {
            // Same Secrets Manager mechanism already approved for provider credentials (F002 §8) -
            // not a new AWS storage choice, just one more secret in the same store.
            try (SecretsManagerClient client = SecretsManagerClient.builder().region(Region.of(region)).build()) {
                return client.getSecretValue(GetSecretValueRequest.builder().secretId(secretRef).build())
                        .secretString();
            }
        }
        String plain = System.getenv("JWT_SIGNING_KEY");
        if (plain == null || plain.isBlank()) {
            throw new IllegalStateException(
                    "Set JWT_SIGNING_KEY_SECRET_REF (production) or JWT_SIGNING_KEY (local testing).");
        }
        return plain;
    }

    private static Duration parseDuration(String iso8601, Duration fallback) {
        return (iso8601 == null || iso8601.isBlank()) ? fallback : Duration.parse(iso8601);
    }
}
