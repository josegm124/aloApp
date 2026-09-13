package com.cead.platform.infra;

import java.util.HashMap;
import java.util.Map;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.Stack;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.services.apigateway.LambdaIntegration;
import software.amazon.awscdk.services.apigateway.Resource;
import software.amazon.awscdk.services.apigateway.RestApi;
import software.amazon.awscdk.services.dynamodb.Attribute;
import software.amazon.awscdk.services.dynamodb.AttributeType;
import software.amazon.awscdk.services.dynamodb.BillingMode;
import software.amazon.awscdk.services.dynamodb.GlobalSecondaryIndexProps;
import software.amazon.awscdk.services.dynamodb.ProjectionType;
import software.amazon.awscdk.services.dynamodb.Table;
import software.amazon.awscdk.services.lambda.Code;
import software.amazon.awscdk.services.lambda.Function;
import software.amazon.awscdk.services.lambda.Runtime;
import software.amazon.awscdk.services.secretsmanager.Secret;
import software.constructs.Construct;

/**
 * F002's Minimal AWS Control Plane. Provisions exactly what a first production vertical slice
 * needs and nothing else (source doc non-goals: no Stripe, no Subscriptions/Entitlements/Usage/
 * ExecutionAudit tables here - those belong to F003+).
 *
 * <p><b>Authorizer attachment is an intentional phase boundary, not an F002 gap.</b> This stack
 * creates and IAM-permissions the {@code JwtLambdaAuthorizerHandler} Lambda function, but does
 * NOT create the CDK {@code TokenAuthorizer}/{@code AWS::ApiGateway::Authorizer} construct or
 * attach it to any Method yet. AWS CDK's {@code TokenAuthorizer} L2 construct hard-fails synthesis
 * if it is not referenced by at least one Method - confirmed empirically, not assumed - and F002
 * has no protected route to attach it to: all four routes here (register/login/refresh/logout)
 * are deliberately public (D2). Rejected alternatives: protecting one of the four public routes
 * (would break login/refresh - you can't hold a JWT before logging in), and adding an artificial
 * endpoint solely to give the Authorizer somewhere to attach (out of F002's scope). F003 - which
 * introduces the first real protected route (Mailchimp) - creates the {@code TokenAuthorizer}
 * backed by this same handler and attaches it there; see F003's task list.
 */
public class PlatformStack extends Stack {

    private static final String LAMBDA_JAR_PATH =
            System.getProperty(
                    "platform.lambda.jar",
                    "../../services/platform-service/target/platform-service-1.0.0-aws.jar");

    public PlatformStack(final Construct scope, final String id) {
        this(scope, id, null);
    }

    public PlatformStack(final Construct scope, final String id, final StackProps props) {
        super(scope, id, props);

        Table usersTable = usersTable();
        Table refreshTokensTable = refreshTokensTable();
        Table integrationsTable = integrationsTable();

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

        // Not attaching JwtLambdaAuthorizerHandler to API Gateway yet - see class javadoc. All
        // four routes below are public with no authorizer configured (F003 attaches the
        // TokenAuthorizer to its first protected Mailchimp Method instead).
        RestApi api = RestApi.Builder.create(this, "PlatformApi").restApiName("aloapp-platform-api").build();

        Resource auth = api.getRoot().addResource("api").addResource("v1").addResource("auth");
        auth.addResource("register").addMethod("POST", new LambdaIntegration(registerFn));
        auth.addResource("login").addMethod("POST", new LambdaIntegration(loginFn));
        auth.addResource("refresh").addMethod("POST", new LambdaIntegration(refreshFn));
        auth.addResource("logout").addMethod("POST", new LambdaIntegration(logoutFn));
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
        // Provisioned now (F002), not yet granted to any Lambda - no product Lambda reads/writes
        // it until F003+ actually needs integration metadata.
        return Table.Builder.create(this, "IntegrationsTable")
                .tableName("aloapp-integrations")
                .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                .sortKey(Attribute.builder().name("provider").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    private Function authLambda(String id, String handlerSimpleClassName, Map<String, String> env) {
        return Function.Builder.create(this, id)
                .runtime(Runtime.JAVA_17)
                .handler("com.cead.platform.lambda." + handlerSimpleClassName + "::handleRequest")
                .code(Code.fromAsset(LAMBDA_JAR_PATH))
                .memorySize(512)
                .timeout(Duration.seconds(15))
                .environment(env)
                .build();
    }
}
