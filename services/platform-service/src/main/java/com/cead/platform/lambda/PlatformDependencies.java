package com.cead.platform.lambda;

import com.cead.platform.application.auth.LoginUseCase;
import com.cead.platform.application.auth.LogoutUseCase;
import com.cead.platform.application.auth.RefreshTokenService;
import com.cead.platform.application.auth.RefreshUseCase;
import com.cead.platform.application.auth.RegisterUserUseCase;
import com.cead.platform.application.billing.AllowedRedirectOrigins;
import com.cead.platform.application.billing.CreateCheckoutSessionUseCase;
import com.cead.platform.application.billing.CreatePortalSessionUseCase;
import com.cead.platform.application.billing.GetSubscriptionStatusUseCase;
import com.cead.platform.application.billing.ManageSubscriptionProductsUseCase;
import com.cead.platform.application.billing.ProcessStripeWebhookUseCase;
import com.cead.platform.application.billing.StripeGateway;
import com.cead.platform.application.billing.StripeProductCatalog;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.setup.CompleteIntegrationSetupUseCase;
import com.cead.platform.application.setup.CreateIntegrationSetupSessionUseCase;
import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.config.PlatformSetupAwsProperties;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.billing.StripeEventRepository;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.entitlement.EntitlementRepository;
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
import com.cead.platform.infrastructure.billing.DynamoDbStripeEventRepository;
import com.cead.platform.infrastructure.billing.DynamoDbSubscriptionRepository;
import com.cead.platform.infrastructure.billing.StripeApiGateway;
import com.cead.platform.infrastructure.security.BCryptPasswordHasher;
import com.cead.platform.infrastructure.setup.DynamoDbSetupSessionRepository;
import com.cead.platform.infrastructure.token.JwtAccessTokenService;
import com.cead.platform.infrastructure.token.SecureRandomRefreshTokenGenerator;
import com.cead.platform.infrastructure.token.Sha256RefreshTokenHasher;
import com.stripe.StripeClient;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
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
    final UserRepository userRepository;
    final CreateCheckoutSessionUseCase createCheckoutSessionUseCase;
    final ManageSubscriptionProductsUseCase manageSubscriptionProductsUseCase;
    final CreatePortalSessionUseCase createPortalSessionUseCase;
    final GetSubscriptionStatusUseCase getSubscriptionStatusUseCase;
    final ProcessStripeWebhookUseCase processStripeWebhookUseCase;
    /** Resolved once at cold start, reused across warm invocations - passed per-request to {@link ProcessStripeWebhookUseCase#execute}. */
    final String stripeWebhookSigningSecret;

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

        Clock clock = Clock.systemUTC();

        // Needed by every non-auth Lambda too (billing looks up the user's email for Stripe) - not
        // gated behind the JWT-signing-key check below, since resolving it needs no JWT key at all.
        this.userRepository = new DynamoDbUserRepository(enhancedClient, awsProperties);

        // Stage 4's 3 setup-session Lambdas (and now Stage/Block C's 4 billing Lambdas) deliberately
        // never get JWT_SIGNING_KEY_SECRET_REF in their CDK environment - like every Mailchimp/
        // Lusha/Gmail Lambda, they never validate a JWT themselves (the Authorizer already did
        // that), so granting them read access to the signing-key secret would be an unnecessary IAM
        // broadening this project's least-privilege discipline (EPCC_PLAN.md §I3) forbids. The four
        // auth Lambdas (Register/Login/Refresh/Logout) always have the env var set via commonEnv,
        // so this branch is always taken for them - behavior there is unchanged. A handler that
        // genuinely needs one of the fields below while this branch is skipped would see a
        // NullPointerException on first use rather than this constructor's own fail-fast
        // IllegalStateException - an accepted tradeoff, since no handler that actually needs them
        // is ever deployed without the env var (verified by the CDK diff before every deploy).
        String jwtSigningKey = resolveSecretOrEnv("JWT_SIGNING_KEY_SECRET_REF", "JWT_SIGNING_KEY", awsProperties.region());
        if (jwtSigningKey != null) {
            RefreshTokenRepository refreshTokenRepository =
                    new DynamoDbRefreshTokenRepository(enhancedClient, awsProperties);
            PasswordHasher passwordHasher = new BCryptPasswordHasher();

            PlatformAuthProperties authProperties =
                    new PlatformAuthProperties(
                            parseDuration(System.getenv("ACCESS_TOKEN_TTL"), Duration.ofMinutes(15)),
                            parseDuration(System.getenv("REFRESH_TOKEN_TTL"), Duration.ofDays(30)),
                            jwtSigningKey);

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
        } else {
            this.accessTokenService = null;
            this.registerUserUseCase = null;
            this.loginUseCase = null;
            this.refreshUseCase = null;
            this.logoutUseCase = null;
        }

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
        EntitlementRepository entitlementRepository = new DynamoDbEntitlementRepository(enhancedClient, catalogProperties);
        this.entitlementChecker = new EntitlementChecker(entitlementRepository);
        this.auditRepository = new DynamoDbAuditRepository(enhancedClient, catalogProperties);
        this.setupSessionRepository = new DynamoDbSetupSessionRepository(enhancedClient, setupProperties, clock);

        this.createIntegrationSetupSessionUseCase =
                new CreateIntegrationSetupSessionUseCase(setupSessionRepository, entitlementChecker, clock);
        this.completeIntegrationSetupUseCase =
                new CompleteIntegrationSetupUseCase(setupSessionRepository, integrationMetadataRepository, secretStore);

        // Block C: Stripe billing. Same "resolve via Secrets Manager ref, fall back to a plain env
        // var for local testing" pattern as the JWT signing key above - one real secret store
        // mechanism, not a second one invented for Stripe.
        String stripeApiKey = resolveSecretOrEnv("STRIPE_API_KEY_SECRET_REF", "STRIPE_API_KEY", awsProperties.region());
        this.stripeWebhookSigningSecret = resolveSecretOrEnv("STRIPE_WEBHOOK_SIGNING_SECRET_REF", "STRIPE_WEBHOOK_SIGNING_SECRET", awsProperties.region());
        StripeGateway stripeGateway = new StripeApiGateway(new StripeClient(stripeApiKey == null ? "sk_not_configured" : stripeApiKey));
        StripeProductCatalog stripeProductCatalog =
                new StripeProductCatalog(
                        System.getenv("STRIPE_PRICE_MAILCHIMP"),
                        System.getenv("STRIPE_PRICE_LUSHA"),
                        System.getenv("STRIPE_PRICE_GMAIL"),
                        System.getenv("STRIPE_PRICE_MEETING"),
                        System.getenv("STRIPE_PRICE_FULL_BUNDLE"),
                        System.getenv("STRIPE_PRICE_GCP_TERRAFORM"),
                        System.getenv("STRIPE_PRICE_CREATIVE_DIRECTION"));
        SubscriptionRepository subscriptionRepository = new DynamoDbSubscriptionRepository(enhancedClient, System.getenv("SUBSCRIPTIONS_TABLE_NAME"));
        StripeEventRepository stripeEventRepository = new DynamoDbStripeEventRepository(enhancedClient, System.getenv("STRIPE_EVENTS_TABLE_NAME"));
        // Closes a real open-redirect gap (Web V1's first live use): fails closed on purpose - an
        // unset/empty WEB_APP_ALLOWED_ORIGINS rejects every redirect rather than silently allowing
        // any origin through, same fail-closed spirit as EntitlementChecker.
        AllowedRedirectOrigins allowedRedirectOrigins = new AllowedRedirectOrigins(parseOrigins(System.getenv("WEB_APP_ALLOWED_ORIGINS")));

        this.createCheckoutSessionUseCase =
                new CreateCheckoutSessionUseCase(subscriptionRepository, stripeGateway, stripeProductCatalog, allowedRedirectOrigins, clock);
        this.manageSubscriptionProductsUseCase =
                new ManageSubscriptionProductsUseCase(subscriptionRepository, stripeGateway, stripeProductCatalog);
        this.createPortalSessionUseCase = new CreatePortalSessionUseCase(subscriptionRepository, stripeGateway, allowedRedirectOrigins);
        this.getSubscriptionStatusUseCase = new GetSubscriptionStatusUseCase(subscriptionRepository, entitlementRepository);
        this.processStripeWebhookUseCase =
                new ProcessStripeWebhookUseCase(
                        stripeGateway, stripeEventRepository, subscriptionRepository, entitlementRepository, stripeProductCatalog, auditRepository, clock);
    }

    /**
     * Resolves a secret from Secrets Manager (preferred - {@code secretRefEnvVar} names which
     * secret) or a plain env var (local testing only), returning null if this Lambda has neither
     * set - the caller decides whether that's fine (Stage 4's setup Lambdas, Block C's billing
     * Lambdas) or should skip the dependent beans entirely (the four auth Lambdas' JWT key).
     */
    private static String resolveSecretOrEnv(String secretRefEnvVar, String plainEnvVar, String region) {
        String secretRef = System.getenv(secretRefEnvVar);
        if (secretRef != null && !secretRef.isBlank()) {
            // Same Secrets Manager mechanism already approved for provider credentials (F002 §8) -
            // not a new AWS storage choice, just one more secret in the same store.
            try (SecretsManagerClient client = SecretsManagerClient.builder().region(Region.of(region)).build()) {
                return client.getSecretValue(GetSecretValueRequest.builder().secretId(secretRef).build())
                        .secretString();
            }
        }
        String plain = System.getenv(plainEnvVar);
        return (plain == null || plain.isBlank()) ? null : plain;
    }

    private static Duration parseDuration(String iso8601, Duration fallback) {
        return (iso8601 == null || iso8601.isBlank()) ? fallback : Duration.parse(iso8601);
    }

    private static Set<String> parseOrigins(String commaSeparated) {
        if (commaSeparated == null || commaSeparated.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(commaSeparated.split(",")).map(String::trim).filter(s -> !s.isBlank()).collect(Collectors.toSet());
    }
}
