package com.cead.platform.infra;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.Stack;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.services.apigateway.AuthorizationType;
import software.amazon.awscdk.services.apigateway.LambdaIntegration;
import software.amazon.awscdk.services.apigateway.MethodOptions;
import software.amazon.awscdk.services.apigateway.Resource;
import software.amazon.awscdk.services.apigateway.RestApi;
import software.amazon.awscdk.services.apigateway.TokenAuthorizer;
import software.amazon.awscdk.services.dynamodb.Attribute;
import software.amazon.awscdk.services.dynamodb.AttributeType;
import software.amazon.awscdk.services.dynamodb.BillingMode;
import software.amazon.awscdk.services.dynamodb.GlobalSecondaryIndexProps;
import software.amazon.awscdk.services.dynamodb.ProjectionType;
import software.amazon.awscdk.services.dynamodb.Table;
import software.amazon.awscdk.services.iam.Effect;
import software.amazon.awscdk.services.iam.PolicyStatement;
import software.amazon.awscdk.services.lambda.Code;
import software.amazon.awscdk.services.lambda.Function;
import software.amazon.awscdk.services.lambda.Runtime;
import software.amazon.awscdk.services.secretsmanager.Secret;
import software.constructs.Construct;

/**
 * F002's Minimal AWS Control Plane, plus F003's first protected vertical slice (Mailchimp).
 *
 * <p><b>Authorizer attachment, completed here.</b> F002 created and IAM-permissioned the
 * {@code JwtLambdaAuthorizerHandler} Lambda function but could not create the CDK
 * {@code TokenAuthorizer}/{@code AWS::ApiGateway::Authorizer} construct - it hard-fails synthesis
 * unless attached to at least one Method, and F002 had no protected route. F003's two Mailchimp
 * Methods are that first protected route: the {@code TokenAuthorizer} is created here, backed by
 * the same F002 handler, cache TTL=0, and attached to those two Methods only. The four auth
 * routes remain public, unchanged.
 */
public class PlatformStack extends Stack {

    private static final String PLATFORM_LAMBDA_JAR_PATH =
            System.getProperty(
                    "platform.lambda.jar",
                    "../../services/platform-service/target/platform-service-1.0.0-aws.jar");
    private static final String MAILCHIMP_LAMBDA_JAR_PATH =
            System.getProperty(
                    "mailchimp.lambda.jar",
                    "../../services/mailchimp-service/target/mailchimp-service-1.0.0-aws.jar");

    public PlatformStack(final Construct scope, final String id) {
        this(scope, id, null);
    }

    public PlatformStack(final Construct scope, final String id, final StackProps props) {
        super(scope, id, props);

        Table usersTable = usersTable();
        Table refreshTokensTable = refreshTokensTable();
        Table integrationsTable = integrationsTable();
        Table entitlementsTable = entitlementsTable();
        Table usageTable = usageTable();
        Table auditTable = auditTable();

        // Placeholder value only - the real 256-bit base64 key must be set post-deploy via
        // `aws secretsmanager put-secret-value` (D confirmed: AWS-managed KMS key, no CMK; this
        // construct never sets a KmsKeyId, so Secrets Manager applies its default).
        Secret jwtSigningKeySecret =
                Secret.Builder.create(this, "JwtSigningKeySecret")
                        .secretName("aloapp/platform/jwt-signing-key")
                        .description(
                                "F001/F002 access-token signing key (base64, >=256 bits). Placeholder value at"
                                        + " creation - set the real value with `aws secretsmanager put-secret-value`"
                                        + " before relying on this stack.")
                        .build();

        Map<String, String> commonEnv = new HashMap<>();
        commonEnv.put("USERS_TABLE_NAME", usersTable.getTableName());
        commonEnv.put("REFRESH_TOKENS_TABLE_NAME", refreshTokensTable.getTableName());
        commonEnv.put("INTEGRATIONS_TABLE_NAME", integrationsTable.getTableName());
        commonEnv.put("JWT_SIGNING_KEY_SECRET_REF", jwtSigningKeySecret.getSecretName());

        Function registerFn = authLambda("RegisterFunction", "RegisterLambdaHandler", commonEnv);
        Function loginFn = authLambda("LoginFunction", "LoginLambdaHandler", commonEnv);
        Function refreshFn = authLambda("RefreshFunction", "RefreshLambdaHandler", commonEnv);
        Function logoutFn = authLambda("LogoutFunction", "LogoutLambdaHandler", commonEnv);

        // The Authorizer only ever reads the signing key - it never touches DynamoDB, so it gets
        // no table grants at all (least privilege).
        Map<String, String> authorizerEnv = Map.of("JWT_SIGNING_KEY_SECRET_REF", jwtSigningKeySecret.getSecretName());
        Function authorizerFn = authLambda("AuthorizerFunction", "JwtLambdaAuthorizerHandler", authorizerEnv);
        jwtSigningKeySecret.grantRead(authorizerFn);

        for (Function fn : new Function[] {registerFn, loginFn, refreshFn, logoutFn}) {
            usersTable.grantReadWriteData(fn);
            refreshTokensTable.grantReadWriteData(fn);
            jwtSigningKeySecret.grantRead(fn);
        }

        RestApi api = RestApi.Builder.create(this, "PlatformApi").restApiName("aloapp-platform-api").build();

        // The four auth routes stay public - no authorizer configured, unchanged from F002.
        Resource auth = api.getRoot().addResource("api").addResource("v1").addResource("auth");
        auth.addResource("register").addMethod("POST", new LambdaIntegration(registerFn));
        auth.addResource("login").addMethod("POST", new LambdaIntegration(loginFn));
        auth.addResource("refresh").addMethod("POST", new LambdaIntegration(refreshFn));
        auth.addResource("logout").addMethod("POST", new LambdaIntegration(logoutFn));

        // F003: Mailchimp Lambdas. Neither validates JWTs itself or needs the signing-key secret -
        // the Authorizer already resolved userId before either of these is ever invoked.
        Map<String, String> mailchimpEnv = new HashMap<>();
        mailchimpEnv.put("APP_PLATFORM_AWS_REGION", getRegion());
        mailchimpEnv.put("APP_PLATFORM_AWS_INTEGRATIONS_TABLE_NAME", integrationsTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_USAGE_TABLE_NAME", usageTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_AUDIT_TABLE_NAME", auditTable.getTableName());
        // MAILCHIMP_MONTHLY_REQUEST_LIMIT is deliberately NOT set here: the real number is an
        // unresolved product/commercial decision (see F003 completion report). EnvUsageLimitProvider
        // fails fast with a clear error until an operator configures this Lambda's environment
        // directly - never a default this stack invents.

        Function mailchimpExportFn =
                mailchimpLambda("MailchimpExportFunction", "MailchimpExportLambdaHandler", mailchimpEnv);
        Function mailchimpImportFn =
                mailchimpLambda("MailchimpImportFunction", "MailchimpImportLambdaHandler", mailchimpEnv);

        PolicyStatement readUserSecrets =
                PolicyStatement.Builder.create()
                        .effect(Effect.ALLOW)
                        .actions(List.of("secretsmanager:GetSecretValue"))
                        // Provider secrets are created per-user at runtime (F003 §5/§6), not
                        // pre-provisioned by CDK - scoped by ARN pattern, not a specific Secret
                        // construct, and read-only: these Lambdas never write a provider secret.
                        .resources(List.of("arn:aws:secretsmanager:" + getRegion() + ":" + getAccount() + ":secret:aloapp/users/*"))
                        .build();

        for (Function fn : new Function[] {mailchimpExportFn, mailchimpImportFn}) {
            integrationsTable.grantReadData(fn);
            entitlementsTable.grantReadData(fn);
            usageTable.grantReadWriteData(fn); // increments its own counter
            auditTable.grantWriteData(fn); // write-only: these Lambdas never read their own audit trail back
            fn.addToRolePolicy(readUserSecrets);
        }

        TokenAuthorizer jwtAuthorizer =
                TokenAuthorizer.Builder.create(this, "JwtAuthorizer")
                        .handler(authorizerFn)
                        .identitySource("method.request.header.Authorization")
                        // D2a, final: caching disabled - every request is re-evaluated.
                        .resultsCacheTtl(Duration.seconds(0))
                        .build();

        MethodOptions protectedRoute =
                MethodOptions.builder().authorizationType(AuthorizationType.CUSTOM).authorizer(jwtAuthorizer).build();

        Resource mailchimp = api.getRoot().addResource("mailchimp");
        mailchimp.addResource("export").addMethod("POST", new LambdaIntegration(mailchimpExportFn), protectedRoute);
        mailchimp.addResource("import").addMethod("POST", new LambdaIntegration(mailchimpImportFn), protectedRoute);
    }

    private Table usersTable() {
        Table table =
                Table.Builder.create(this, "UsersTable")
                        .tableName("aloapp-users")
                        .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                        .billingMode(BillingMode.PAY_PER_REQUEST)
                        .removalPolicy(RemovalPolicy.RETAIN)
                        .build();
        table.addGlobalSecondaryIndex(
                GlobalSecondaryIndexProps.builder()
                        .indexName("email-index")
                        .partitionKey(Attribute.builder().name("email").type(AttributeType.STRING).build())
                        .projectionType(ProjectionType.ALL)
                        .build());
        return table;
    }

    private Table refreshTokensTable() {
        Table table =
                Table.Builder.create(this, "RefreshTokensTable")
                        .tableName("aloapp-refresh-tokens")
                        .partitionKey(Attribute.builder().name("id").type(AttributeType.STRING).build())
                        .billingMode(BillingMode.PAY_PER_REQUEST)
                        .removalPolicy(RemovalPolicy.RETAIN)
                        .build();
        table.addGlobalSecondaryIndex(
                GlobalSecondaryIndexProps.builder()
                        .indexName("token-hash-index")
                        .partitionKey(Attribute.builder().name("tokenHash").type(AttributeType.STRING).build())
                        .projectionType(ProjectionType.ALL)
                        .build());
        table.addGlobalSecondaryIndex(
                GlobalSecondaryIndexProps.builder()
                        .indexName("family-index")
                        .partitionKey(Attribute.builder().name("familyId").type(AttributeType.STRING).build())
                        .projectionType(ProjectionType.ALL)
                        .build());
        return table;
    }

    private Table integrationsTable() {
        // Partition userId, sort integrationId (F004 correction: was sort=provider, one record per
        // provider - too narrow for a multi-account provider like Gmail). integrationId equals
        // provider for single-account providers (Mailchimp, Lusha); a multi-account provider mints
        // one integrationId per connected account. provider-index (GSI: partition userId, sort
        // provider) supports listing every integration a user has for one provider either way.
        Table table =
                Table.Builder.create(this, "IntegrationsTable")
                        .tableName("aloapp-integrations")
                        .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                        .sortKey(Attribute.builder().name("integrationId").type(AttributeType.STRING).build())
                        .billingMode(BillingMode.PAY_PER_REQUEST)
                        .removalPolicy(RemovalPolicy.RETAIN)
                        .build();
        table.addGlobalSecondaryIndex(
                GlobalSecondaryIndexProps.builder()
                        .indexName("provider-index")
                        .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                        .sortKey(Attribute.builder().name("provider").type(AttributeType.STRING).build())
                        .projectionType(ProjectionType.ALL)
                        .build());
        return table;
    }

    private Table entitlementsTable() {
        // Minimal F003 shape only - the full Stripe/bundle subscription-synchronization lifecycle
        // that would populate this table is explicitly deferred (see EntitlementRepository javadoc).
        return Table.Builder.create(this, "EntitlementsTable")
                .tableName("aloapp-entitlements")
                .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                .sortKey(Attribute.builder().name("product").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    private Table usageTable() {
        // Partition userId, sort "product#period" (e.g. "MAILCHIMP#2026-09") - independent counters
        // per product, lazy period rollover, no cron reset. See DynamoDbUsageCounterRepository.
        return Table.Builder.create(this, "UsageTable")
                .tableName("aloapp-usage")
                .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                .sortKey(Attribute.builder().name("productPeriod").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    private Table auditTable() {
        // Partition userId, sort executionId - one immutable row per Lambda call, write-only from
        // the product Lambdas' side (see the write-only grant above). No read/query path exists
        // yet; this is the minimal "audit record per call" the F003 envelope requires.
        return Table.Builder.create(this, "AuditTable")
                .tableName("aloapp-audit")
                .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                .sortKey(Attribute.builder().name("executionId").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    private Function authLambda(String id, String handlerSimpleClassName, Map<String, String> env) {
        return Function.Builder.create(this, id)
                .runtime(Runtime.JAVA_17)
                .handler("com.cead.platform.lambda." + handlerSimpleClassName + "::handleRequest")
                .code(Code.fromAsset(PLATFORM_LAMBDA_JAR_PATH))
                .memorySize(512)
                .timeout(Duration.seconds(15))
                .environment(env)
                .build();
    }

    private Function mailchimpLambda(String id, String handlerSimpleClassName, Map<String, String> env) {
        return Function.Builder.create(this, id)
                .runtime(Runtime.JAVA_17)
                .handler("com.cead.prospect.lambda." + handlerSimpleClassName + "::handleRequest")
                .code(Code.fromAsset(MAILCHIMP_LAMBDA_JAR_PATH))
                .memorySize(512)
                // Higher than the auth Lambdas': a Mailchimp export can call the provider several
                // times (campaigns, reports, recipient activity) before returning.
                .timeout(Duration.seconds(60))
                .environment(env)
                .build();
    }
}
