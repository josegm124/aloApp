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
 * F002's Minimal AWS Control Plane, plus F003's first protected vertical slice (Mailchimp),
 * F004's Gmail vertical slice, and F005's Lusha vertical slice.
 *
 * <p><b>Authorizer attachment, completed in F003.</b> F002 created and IAM-permissioned the
 * {@code JwtLambdaAuthorizerHandler} Lambda function but could not create the CDK
 * {@code TokenAuthorizer}/{@code AWS::ApiGateway::Authorizer} construct - it hard-fails synthesis
 * unless attached to at least one Method, and F002 had no protected route. F003's two Mailchimp
 * Methods were that first protected route; F004 attaches the same Authorizer to six of Gmail's
 * seven routes - {@code /gmail/oauth/callback} stays public (F004 §6): Google's redirect cannot
 * carry a Bearer token, so it relies on {@code GmailOAuthCallbackLambdaHandler}'s own single-use
 * {@code state} check instead of the Authorizer.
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
    private static final String GMAIL_LAMBDA_JAR_PATH =
            System.getProperty("gmail.lambda.jar", "../../services/gmail-service/target/gmail-service-1.0.0-aws.jar");
    private static final String LUSHA_LAMBDA_JAR_PATH =
            System.getProperty("lusha.lambda.jar", "../../services/lusha-service/target/lusha-service-1.0.0-aws.jar");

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
        Table gmailOAuthStateTable = gmailOAuthStateTable();
        Table setupSessionsTable = setupSessionsTable();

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

        // F004: the Google Cloud OAuth client's own id/secret - platform-wide (one per aloApp
        // deployment, not per-user), same "CDK-provisioned placeholder, real value set post-deploy"
        // pattern as jwtSigningKeySecret above. See F004 completion report for why this needed no
        // new architecture decision: F002 already established the precedent for a platform-wide
        // secret in Secrets Manager.
        Secret googleOAuthClientSecret =
                Secret.Builder.create(this, "GoogleOAuthClientSecret")
                        .secretName("aloapp/platform/google-oauth-client")
                        .description(
                                "Google Cloud OAuth client id/secret for the Gmail connect flow (JSON:"
                                        + " {clientId, clientSecret}). Placeholder value at creation - set the real"
                                        + " value with `aws secretsmanager put-secret-value` before relying on this"
                                        + " stack.")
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

        // Stage 4: credential onboarding (B1/B3). Also platform-service Lambdas, same as the four
        // auth routes above - provider-agnostic (mailchimp/lusha only, Gmail keeps its own OAuth
        // flow per B7), so this belongs alongside auth rather than inside any one product's block.
        Map<String, String> setupEnv = new HashMap<>();
        setupEnv.put("INTEGRATIONS_TABLE_NAME", integrationsTable.getTableName());
        setupEnv.put("ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        setupEnv.put("AUDIT_TABLE_NAME", auditTable.getTableName());
        setupEnv.put("SETUP_SESSIONS_TABLE_NAME", setupSessionsTable.getTableName());
        // Same "build the URL manually, don't use api.url()/urlForPath()" reasoning as Gmail's own
        // redirect URI above - those resolve through the API's Deployment/Stage, which depends on
        // every Method including these same setup Lambdas, creating a circular dependency.
        setupEnv.put(
                "SETUP_BASE_URL", "https://" + api.getRestApiId() + ".execute-api." + getRegion() + ".amazonaws.com/prod/integrations");

        Function createSetupSessionFn =
                authLambda("CreateIntegrationSetupSessionFunction", "CreateIntegrationSetupSessionLambdaHandler", setupEnv);
        Function setupPageFn = authLambda("IntegrationSetupPageFunction", "IntegrationSetupPageLambdaHandler", setupEnv);
        Function completeSetupFn =
                authLambda("CompleteIntegrationSetupFunction", "CompleteIntegrationSetupLambdaHandler", setupEnv);

        // Create: reads entitlements, only ever writes a new setup-session row.
        entitlementsTable.grantReadData(createSetupSessionFn);
        setupSessionsTable.grantWriteData(createSetupSessionFn);
        auditTable.grantWriteData(createSetupSessionFn);

        // Page (GET): read-only peek, never consumes - see IntegrationSetupPageLambdaHandler's javadoc.
        setupSessionsTable.grantReadData(setupPageFn);

        // Complete (POST): consumes (delete) the session, writes the new integration record and its
        // secret. Same aloapp/users/* PutSecretValue/CreateSecret shape Gmail's own connect flow
        // needs (declared again here, not reused, since that policy is declared later in this
        // constructor as part of the Gmail block - this keeps Stage 4's block self-contained rather
        // than reordering the already-frozen Mailchimp/Gmail/Lusha blocks below).
        PolicyStatement writeUserSecrets =
                PolicyStatement.Builder.create()
                        .effect(Effect.ALLOW)
                        .actions(List.of("secretsmanager:PutSecretValue", "secretsmanager:CreateSecret"))
                        .resources(List.of("arn:aws:secretsmanager:" + getRegion() + ":" + getAccount() + ":secret:aloapp/users/*"))
                        .build();
        setupSessionsTable.grantReadWriteData(completeSetupFn);
        integrationsTable.grantWriteData(completeSetupFn);
        auditTable.grantWriteData(completeSetupFn);
        completeSetupFn.addToRolePolicy(writeUserSecrets);

        // F003: Mailchimp Lambdas. Neither validates JWTs itself or needs the signing-key secret -
        // the Authorizer already resolved userId before either of these is ever invoked.
        Map<String, String> mailchimpEnv = new HashMap<>();
        mailchimpEnv.put("APP_PLATFORM_AWS_REGION", getRegion());
        mailchimpEnv.put("APP_PLATFORM_AWS_INTEGRATIONS_TABLE_NAME", integrationsTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_USAGE_TABLE_NAME", usageTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_AUDIT_TABLE_NAME", auditTable.getTableName());
        // Stage 2 (2026-09-14): the usage-policy decision closed in EPCC_PLAN.md §11
        // (MAILCHIMP_MONTHLY_REQUEST_LIMIT=500) is now materialized here as IaC, replacing the
        // prior manual post-deploy configuration step - not a new decision, just no longer deferred.
        mailchimpEnv.put("MAILCHIMP_MONTHLY_REQUEST_LIMIT", "500");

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

        // F004: Gmail Lambdas. Same rule as Mailchimp's - no JWT parsing here, the Authorizer
        // already resolved userId (except the callback, deliberately unauthenticated - see below).
        Map<String, String> gmailEnv = new HashMap<>();
        gmailEnv.put("APP_PLATFORM_AWS_REGION", getRegion());
        gmailEnv.put("APP_PLATFORM_AWS_INTEGRATIONS_TABLE_NAME", integrationsTable.getTableName());
        gmailEnv.put("APP_PLATFORM_AWS_CATALOG_ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        gmailEnv.put("APP_PLATFORM_AWS_CATALOG_USAGE_TABLE_NAME", usageTable.getTableName());
        gmailEnv.put("APP_PLATFORM_AWS_CATALOG_AUDIT_TABLE_NAME", auditTable.getTableName());
        gmailEnv.put("APP_GMAIL_AWS_OAUTH_STATE_TABLE_NAME", gmailOAuthStateTable.getTableName());
        gmailEnv.put("APP_GMAIL_AWS_GOOGLE_OAUTH_CLIENT_SECRET_REF", googleOAuthClientSecret.getSecretName());
        // Built from restApiId + a fixed stage name rather than api.urlForPath()/api.url: those
        // resolve through the API's Deployment/Stage, which depends on every Method (including the
        // Gmail ones backed by these same Lambdas) - using either here as a Lambda environment
        // value creates a genuine circular dependency (confirmed via a real synthesis failure:
        // "Template is undeployable, these resources have a dependency cycle"). RestApi's default
        // stage name is "prod" and nothing in this stack overrides it.
        gmailEnv.put(
                "APP_GMAIL_AWS_REDIRECT_URI",
                "https://" + api.getRestApiId() + ".execute-api." + getRegion() + ".amazonaws.com/prod/gmail/oauth/callback");
        // Stage 2 (2026-09-14): closed usage-policy decision (GMAIL_MONTHLY_REQUEST_LIMIT=2000),
        // same as Mailchimp's above - materialized as IaC, not a new decision.
        gmailEnv.put("GMAIL_MONTHLY_REQUEST_LIMIT", "2000");

        Function gmailAccountsFn = gmailLambda("GmailAccountsFunction", "ListConnectedAccountsLambdaHandler", gmailEnv, 30);
        Function gmailMessagesFn = gmailLambda("GmailMessagesFunction", "ListEmailsLambdaHandler", gmailEnv, 60);
        Function gmailMessageByIdFn = gmailLambda("GmailMessageByIdFunction", "GetEmailLambdaHandler", gmailEnv, 60);
        Function gmailSearchFn = gmailLambda("GmailSearchFunction", "SearchEmailsLambdaHandler", gmailEnv, 60);
        Function gmailConnectFn = gmailLambda("GmailConnectFunction", "ConnectGmailAccountLambdaHandler", gmailEnv, 30);
        Function gmailDisconnectFn = gmailLambda("GmailDisconnectFunction", "DisconnectGmailAccountLambdaHandler", gmailEnv, 30);
        Function gmailCallbackFn = gmailLambda("GmailCallbackFunction", "GmailOAuthCallbackLambdaHandler", gmailEnv, 60);

        // Per-user Gmail OAuth secrets (aloapp/users/*/gmail/*) need write/create/delete actions
        // Mailchimp's read-only readUserSecrets statement never needed.
        PolicyStatement writeUserGmailSecrets =
                PolicyStatement.Builder.create()
                        .effect(Effect.ALLOW)
                        .actions(List.of("secretsmanager:PutSecretValue", "secretsmanager:CreateSecret"))
                        .resources(List.of("arn:aws:secretsmanager:" + getRegion() + ":" + getAccount() + ":secret:aloapp/users/*"))
                        .build();
        PolicyStatement deleteUserGmailSecrets =
                PolicyStatement.Builder.create()
                        .effect(Effect.ALLOW)
                        .actions(List.of("secretsmanager:DeleteSecret"))
                        .resources(List.of("arn:aws:secretsmanager:" + getRegion() + ":" + getAccount() + ":secret:aloapp/users/*"))
                        .build();

        // Read-only account management: no Gmail Data API call, no secret access at all.
        integrationsTable.grantReadData(gmailAccountsFn);
        entitlementsTable.grantReadData(gmailAccountsFn);
        auditTable.grantWriteData(gmailAccountsFn);

        // Business/read routes: usage-metered, transparently refresh Google tokens.
        for (Function fn : new Function[] {gmailMessagesFn, gmailMessageByIdFn, gmailSearchFn}) {
            integrationsTable.grantReadData(fn);
            entitlementsTable.grantReadData(fn);
            usageTable.grantReadWriteData(fn); // increments its own counter
            auditTable.grantWriteData(fn);
            fn.addToRolePolicy(readUserSecrets); // retrieve the current tokens
            fn.addToRolePolicy(writeUserGmailSecrets); // persist a refreshed access token
            googleOAuthClientSecret.grantRead(fn); // needed to refresh through Google
        }

        // Connect start: mints a state, never touches IntegrationsTable or a user's Gmail secret.
        entitlementsTable.grantReadData(gmailConnectFn);
        auditTable.grantWriteData(gmailConnectFn);
        gmailOAuthStateTable.grantWriteData(gmailConnectFn);
        googleOAuthClientSecret.grantRead(gmailConnectFn);

        // Disconnect: deletes exactly one integration record and its secret.
        integrationsTable.grantReadWriteData(gmailDisconnectFn);
        entitlementsTable.grantReadData(gmailDisconnectFn);
        auditTable.grantWriteData(gmailDisconnectFn);
        gmailDisconnectFn.addToRolePolicy(deleteUserGmailSecrets);

        // Callback: the one public Gmail route - consumes a state, writes the new integration and
        // its secret. No entitlement/usage check (see F004 completion report: connecting an
        // account is not itself a metered Gmail API call).
        integrationsTable.grantWriteData(gmailCallbackFn);
        auditTable.grantWriteData(gmailCallbackFn);
        gmailOAuthStateTable.grantReadWriteData(gmailCallbackFn);
        gmailCallbackFn.addToRolePolicy(writeUserGmailSecrets);
        googleOAuthClientSecret.grantRead(gmailCallbackFn);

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

        // Stage 4: /integrations/{provider}/setup is protected (mints a link); the {token} sub-
        // resource is deliberately public (see IntegrationSetupPageLambdaHandler's javadoc) - a
        // real browser follows this link with no Bearer token, only the token itself.
        Resource integrationsSetup =
                api.getRoot().addResource("integrations").addResource("{provider}").addResource("setup");
        integrationsSetup.addMethod("POST", new LambdaIntegration(createSetupSessionFn), protectedRoute);
        Resource integrationsSetupToken = integrationsSetup.addResource("{token}");
        integrationsSetupToken.addMethod("GET", new LambdaIntegration(setupPageFn));
        integrationsSetupToken.addMethod("POST", new LambdaIntegration(completeSetupFn));

        Resource gmail = api.getRoot().addResource("gmail");
        Resource gmailAccounts = gmail.addResource("accounts");
        gmailAccounts.addMethod("GET", new LambdaIntegration(gmailAccountsFn), protectedRoute);
        gmailAccounts.addResource("connect").addMethod("POST", new LambdaIntegration(gmailConnectFn), protectedRoute);
        gmailAccounts
                .addResource("{accountId}")
                .addMethod("DELETE", new LambdaIntegration(gmailDisconnectFn), protectedRoute);

        Resource gmailMessages = gmail.addResource("messages");
        gmailMessages.addMethod("GET", new LambdaIntegration(gmailMessagesFn), protectedRoute);
        gmailMessages.addResource("{messageId}").addMethod("GET", new LambdaIntegration(gmailMessageByIdFn), protectedRoute);

        gmail.addResource("search").addMethod("GET", new LambdaIntegration(gmailSearchFn), protectedRoute);

        // Deliberately public - see this class's javadoc and F004 §6.
        gmail.addResource("oauth").addResource("callback").addMethod("GET", new LambdaIntegration(gmailCallbackFn));

        // F005: Lusha Lambdas. Same rule as Mailchimp's/Gmail's - no JWT parsing here, the
        // Authorizer already resolved userId. Lusha is single-account like Mailchimp (integrationId
        // == provider == "LUSHA"), so its secret-read policy mirrors Mailchimp's readUserSecrets
        // exactly - there is no F005 "connect" Lambda yet (out of this feature's scope, same as
        // Mailchimp never got one either; integration provisioning is assumed to exist by other
        // means).
        Map<String, String> lushaEnv = new HashMap<>();
        lushaEnv.put("APP_PLATFORM_AWS_REGION", getRegion());
        lushaEnv.put("APP_PLATFORM_AWS_INTEGRATIONS_TABLE_NAME", integrationsTable.getTableName());
        lushaEnv.put("APP_PLATFORM_AWS_CATALOG_ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        lushaEnv.put("APP_PLATFORM_AWS_CATALOG_USAGE_TABLE_NAME", usageTable.getTableName());
        lushaEnv.put("APP_PLATFORM_AWS_CATALOG_AUDIT_TABLE_NAME", auditTable.getTableName());
        // Stage 2 (2026-09-14): closed usage-policy decision (LUSHA_MONTHLY_REQUEST_LIMIT=1000),
        // same as Mailchimp's/Gmail's above - materialized as IaC, not a new decision.
        lushaEnv.put("LUSHA_MONTHLY_REQUEST_LIMIT", "1000");
        // app.lusha.account-usage-path is still left unset here - LushaProperties' own
        // NON-AUTHORITATIVE default applies until the real route is confirmed (see F005 planning).
        // Unrelated to the request-count limit above; not part of this stage's closed decision.

        Function lushaUsageFn = lushaLambda("LushaUsageFunction", "LushaUsageLambdaHandler", lushaEnv, 30);
        Function lushaSearchFn = lushaLambda("LushaSearchFunction", "LushaSearchLambdaHandler", lushaEnv, 60);
        Function lushaRevealQuoteFn = lushaLambda("LushaRevealQuoteFunction", "LushaRevealQuoteLambdaHandler", lushaEnv, 30);
        Function lushaRevealFn = lushaLambda("LushaRevealFunction", "LushaRevealLambdaHandler", lushaEnv, 60);

        for (Function fn : new Function[] {lushaUsageFn, lushaSearchFn, lushaRevealQuoteFn, lushaRevealFn}) {
            integrationsTable.grantReadData(fn);
            entitlementsTable.grantReadData(fn);
            auditTable.grantWriteData(fn);
            fn.addToRolePolicy(readUserSecrets);
        }
        // Only the two metered business routes touch the usage counter (F005: usage/quote are
        // deliberately non-metered account-management/preview checks - see the handlers' javadoc).
        for (Function fn : new Function[] {lushaSearchFn, lushaRevealFn}) {
            usageTable.grantReadWriteData(fn);
        }

        Resource lusha = api.getRoot().addResource("lusha");
        lusha.addResource("usage").addMethod("GET", new LambdaIntegration(lushaUsageFn), protectedRoute);
        lusha.addResource("search").addMethod("POST", new LambdaIntegration(lushaSearchFn), protectedRoute);
        Resource lushaReveal = lusha.addResource("reveal");
        lushaReveal.addResource("quote").addMethod("POST", new LambdaIntegration(lushaRevealQuoteFn), protectedRoute);
        lushaReveal.addMethod("POST", new LambdaIntegration(lushaRevealFn), protectedRoute);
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

    private Table gmailOAuthStateTable() {
        // Partition state only - one short-lived row per in-flight Gmail connect attempt. Native
        // DynamoDB TTL on expiresAtEpochSecond is best-effort cleanup; DynamoDbOAuthStateRepository
        // also re-checks expiry on every consume regardless (TTL deletion can lag).
        return Table.Builder.create(this, "GmailOAuthStateTable")
                .tableName("aloapp-gmail-oauth-state")
                .partitionKey(Attribute.builder().name("state").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .timeToLiveAttribute("expiresAtEpochSecond")
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    private Table setupSessionsTable() {
        // Partition tokenHash only - no sort key, one row per in-flight setup handoff, looked up
        // solely by its own hash (Stage 4 B2). Mirrors gmailOAuthStateTable's shape exactly - same
        // native-TTL-plus-application-level-recheck pattern (see DynamoDbSetupSessionRepository).
        return Table.Builder.create(this, "SetupSessionsTable")
                .tableName("aloapp-setup-sessions")
                .partitionKey(Attribute.builder().name("tokenHash").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .timeToLiveAttribute("expiresAtEpochSecond")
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

    private Function gmailLambda(String id, String handlerSimpleClassName, Map<String, String> env, int timeoutSeconds) {
        return Function.Builder.create(this, id)
                .runtime(Runtime.JAVA_17)
                .handler("com.cead.gmail.lambda." + handlerSimpleClassName + "::handleRequest")
                .code(Code.fromAsset(GMAIL_LAMBDA_JAR_PATH))
                .memorySize(512)
                .timeout(Duration.seconds(timeoutSeconds))
                .environment(env)
                .build();
    }

    private Function lushaLambda(String id, String handlerSimpleClassName, Map<String, String> env, int timeoutSeconds) {
        return Function.Builder.create(this, id)
                .runtime(Runtime.JAVA_17)
                .handler("com.cead.prospect.lambda." + handlerSimpleClassName + "::handleRequest")
                .code(Code.fromAsset(LUSHA_LAMBDA_JAR_PATH))
                .memorySize(512)
                .timeout(Duration.seconds(timeoutSeconds))
                .environment(env)
                .build();
    }
}
