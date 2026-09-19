package com.cead.platform.infra;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import software.amazon.awscdk.CfnOutput;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.Stack;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.services.apigateway.AuthorizationType;
import software.amazon.awscdk.services.apigateway.Cors;
import software.amazon.awscdk.services.apigateway.CorsOptions;
import software.amazon.awscdk.services.apigateway.LambdaIntegration;
import software.amazon.awscdk.services.apigateway.MethodOptions;
import software.amazon.awscdk.services.apigateway.Resource;
import software.amazon.awscdk.services.apigateway.RestApi;
import software.amazon.awscdk.services.apigateway.TokenAuthorizer;
import software.amazon.awscdk.services.cloudfront.BehaviorOptions;
import software.amazon.awscdk.services.cloudfront.Distribution;
import software.amazon.awscdk.services.cloudfront.ErrorResponse;
import software.amazon.awscdk.services.cloudfront.IOrigin;
import software.amazon.awscdk.services.cloudfront.ViewerProtocolPolicy;
import software.amazon.awscdk.services.cloudfront.origins.S3BucketOrigin;
import software.amazon.awscdk.services.cloudwatch.Alarm;
import software.amazon.awscdk.services.cloudwatch.ComparisonOperator;
import software.amazon.awscdk.services.cloudwatch.IMetric;
import software.amazon.awscdk.services.cloudwatch.MathExpression;
import software.amazon.awscdk.services.cloudwatch.Metric;
import software.amazon.awscdk.services.cloudwatch.TreatMissingData;
import software.amazon.awscdk.services.dynamodb.Attribute;
import software.amazon.awscdk.services.dynamodb.AttributeType;
import software.amazon.awscdk.services.dynamodb.BillingMode;
import software.amazon.awscdk.services.dynamodb.GlobalSecondaryIndexProps;
import software.amazon.awscdk.services.dynamodb.ProjectionType;
import software.amazon.awscdk.services.dynamodb.Table;
import software.amazon.awscdk.services.iam.Effect;
import software.amazon.awscdk.services.iam.PolicyStatement;
import software.amazon.awscdk.services.lambda.Alias;
import software.amazon.awscdk.services.lambda.Architecture;
import software.amazon.awscdk.services.lambda.AssetImageCodeProps;
import software.amazon.awscdk.services.lambda.Code;
import software.amazon.awscdk.services.lambda.DockerImageCode;
import software.amazon.awscdk.services.lambda.DockerImageFunction;
import software.amazon.awscdk.services.lambda.Function;
import software.amazon.awscdk.services.lambda.FunctionUrl;
import software.amazon.awscdk.services.lambda.FunctionUrlAuthType;
import software.amazon.awscdk.services.lambda.FunctionUrlOptions;
import software.amazon.awscdk.services.lambda.Runtime;
import software.amazon.awscdk.services.lambda.SnapStartConf;
import software.amazon.awscdk.services.opensearchserverless.CfnAccessPolicy;
import software.amazon.awscdk.services.opensearchserverless.CfnCollection;
import software.amazon.awscdk.services.opensearchserverless.CfnSecurityPolicy;
import software.amazon.awscdk.services.s3.BlockPublicAccess;
import software.amazon.awscdk.services.s3.Bucket;
import software.amazon.awscdk.services.s3.BucketEncryption;
import software.amazon.awscdk.services.s3.EventType;
import software.amazon.awscdk.services.s3.LifecycleRule;
import software.amazon.awscdk.services.s3.NotificationKeyFilter;
import software.amazon.awscdk.services.s3.deployment.BucketDeployment;
import software.amazon.awscdk.services.s3.deployment.Source;
import software.amazon.awscdk.services.s3.notifications.LambdaDestination;
import software.amazon.awscdk.services.secretsmanager.Secret;
import software.amazon.awscdk.services.secretsmanager.SecretStringGenerator;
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
    private static final String MEETING_LAMBDA_JAR_PATH =
            System.getProperty("meeting.lambda.jar", "../../services/meeting-service/target/meeting-service-1.0.0-aws.jar");
    private static final String GCP_TERRAFORM_LAMBDA_JAR_PATH =
            System.getProperty(
                    "gcpterraform.lambda.jar", "../../services/gcp-terraform-service/target/gcp-terraform-service-1.0.0-aws.jar");
    private static final String CREATIVE_DIRECTION_LAMBDA_JAR_PATH =
            System.getProperty(
                    "creativedirection.lambda.jar",
                    "../../services/creative-direction-service/target/creative-direction-service-1.0.0-aws.jar");
    private static final String WEB_APP_DIST_PATH = System.getProperty("webapp.dist", "../../web/aloapp-web/dist");

    /**
     * PROD preparation (V1 production-acceptance prep, not yet deployed): {@code dev} and {@code
     * prod} share this exact class - no architecture fork, no duplicated construct code. {@code
     * dev} keeps every physical resource name it has always had (bare {@code "aloapp-..."}/{@code
     * "aloapp/platform/..."}) so the already-deployed live stack is untouched by this change; {@code
     * prod} gets a parallel {@code "aloapp-prod-..."}/{@code "aloapp/prod/platform/..."} naming
     * scheme instead - see {@link #envName} / {@link #envSecretName}. Closed decision (updated
     * mid-prep from an earlier "separate AWS account" draft): {@code dev} and {@code prod} deploy
     * into the SAME AWS account/region ({@code 830814652644}/{@code us-east-1}, profile
     * {@code aloapp-dev}) as two independent stacks ({@code AloAppPlatformStack} /
     * {@code AloAppPlatformProdStack}) - which makes this naming split the PRIMARY isolation
     * mechanism, not just operator clarity, since there is no account boundary to fall back on.
     * Selected via CDK context: {@code -c environment=prod} (defaults to {@code dev} when unset -
     * see {@code PlatformCdkApp}).
     */
    private final String environment;

    public PlatformStack(final Construct scope, final String id) {
        this(scope, id, "dev", null);
    }

    public PlatformStack(final Construct scope, final String id, final String environment) {
        this(scope, id, environment, null);
    }

    public PlatformStack(final Construct scope, final String id, final StackProps props) {
        this(scope, id, "dev", props);
    }

    public PlatformStack(final Construct scope, final String id, final String environment, final StackProps props) {
        super(scope, id, props);
        if (!"dev".equals(environment) && !"prod".equals(environment)) {
            throw new IllegalArgumentException("environment must be \"dev\" or \"prod\", got: " + environment);
        }
        this.environment = environment;

        Table usersTable = usersTable();
        Table refreshTokensTable = refreshTokensTable();
        Table integrationsTable = integrationsTable();
        Table entitlementsTable = entitlementsTable();
        Table usageTable = usageTable();
        Table auditTable = auditTable();
        Table gmailOAuthStateTable = gmailOAuthStateTable();
        Table setupSessionsTable = setupSessionsTable();
        Table subscriptionsTable = subscriptionsTable();
        Table stripeEventsTable = stripeEventsTable();
        Bucket lushaMailchimpHandoffBucket = lushaMailchimpHandoffBucket();
        Table meetingDocumentsTable = meetingDocumentsTable();
        Bucket meetingDocumentsBucket = meetingDocumentsBucket();

        // Placeholder value only - the real 256-bit base64 key must be set post-deploy via
        // `aws secretsmanager put-secret-value` (D confirmed: AWS-managed KMS key, no CMK; this
        // construct never sets a KmsKeyId, so Secrets Manager applies its default).
        //
        // generateSecretString is constrained for PROD ONLY (never for DEV) - real bug found on the
        // first PROD deploy attempt: JwtAccessTokenService decodes this value with
        // Base64.getDecoder() in its constructor, eagerly, at every Lambda cold start (not lazily on
        // first real request). The unconstrained default GenerateSecretString: {} draws from
        // CloudFormation's full printable-ASCII-punctuation pool, which includes characters
        // (confirmed live: '~') that are not valid Base64 - crashing Lambda init with
        // IllegalArgumentException before the real key is ever set. excludePunctuation(true) leaves
        // only [A-Za-z0-9], a valid Base64 subset; passwordLength(44) is a multiple of 4 (clean
        // Base64 grouping, no padding ambiguity) and decodes to 33 raw bytes (264 bits) - above
        // JwtAccessTokenService's actual floor (io.jsonwebtoken.security.Keys.hmacShaKeyFor throws
        // WeakKeyException below 256 bits/32 bytes). Purely a placeholder-generation constraint -
        // does not change what value ends up signing real tokens, still set post-deploy exactly as
        // documented above.
        //
        // DEV-only exclusion is deliberate and load-bearing, not cosmetic: DEV's jwt-signing-key
        // ALREADY has a real value set (since Stage 1, 2026-09-13) - confirmed live via
        // `aws secretsmanager describe-secret` (LastChangedDate != CreatedDate). AWS's own
        // documented behavior for GenerateSecretString is explicit: "When you make a change to this
        // property, a new secret version is created" (CloudFormation User Guide,
        // AWS::SecretsManager::Secret) - so applying this to DEV's already-configured secret would
        // silently regenerate and overwrite its real signing key on the next `cdk deploy`,
        // invalidating every existing DEV session/token. Only a stack that has never had a real
        // value set (PROD, on its first-ever deploy) is safe to apply this to.
        Secret.Builder jwtSigningKeySecretBuilder =
                Secret.Builder.create(this, "JwtSigningKeySecret")
                        .secretName(envSecretName("jwt-signing-key"))
                        .description(
                                "F001/F002 access-token signing key (base64, >=256 bits). Placeholder value at"
                                        + " creation - set the real value with `aws secretsmanager put-secret-value`"
                                        + " before relying on this stack.");
        if ("prod".equals(environment)) {
            jwtSigningKeySecretBuilder.generateSecretString(
                    SecretStringGenerator.builder().excludePunctuation(true).passwordLength(44).build());
        }
        Secret jwtSigningKeySecret = jwtSigningKeySecretBuilder.build();

        // F004: the Google Cloud OAuth client's own id/secret - platform-wide (one per aloApp
        // deployment, not per-user), same "CDK-provisioned placeholder, real value set post-deploy"
        // pattern as jwtSigningKeySecret above. See F004 completion report for why this needed no
        // new architecture decision: F002 already established the precedent for a platform-wide
        // secret in Secrets Manager.
        Secret googleOAuthClientSecret =
                Secret.Builder.create(this, "GoogleOAuthClientSecret")
                        .secretName(envSecretName("google-oauth-client"))
                        .description(
                                "Google Cloud OAuth client id/secret for the Gmail connect flow (JSON:"
                                        + " {clientId, clientSecret}). Placeholder value at creation - set the real"
                                        + " value with `aws secretsmanager put-secret-value` before relying on this"
                                        + " stack.")
                        .build();

        // Block C: Stripe billing. Same CDK-provisioned-placeholder pattern as the two secrets
        // above - the real Stripe restricted API key and webhook signing secret are only known
        // once a real Stripe account/webhook endpoint exists, set post-deploy via
        // `aws secretsmanager put-secret-value`, never baked into this stack.
        Secret stripeApiKeySecret =
                Secret.Builder.create(this, "StripeApiKeySecret")
                        .secretName(envSecretName("stripe-api-key"))
                        .description(
                                "Stripe restricted API key (rk_..., never a full secret key - stripe-best-practices)."
                                        + " Placeholder value at creation - set the real value with `aws secretsmanager"
                                        + " put-secret-value` before relying on this stack.")
                        .build();
        Secret stripeWebhookSigningSecret =
                Secret.Builder.create(this, "StripeWebhookSigningSecret")
                        .secretName(envSecretName("stripe-webhook-signing-secret"))
                        .description(
                                "Stripe webhook endpoint signing secret (whsec_...), issued when the webhook"
                                        + " endpoint is registered in the Stripe Dashboard/API pointing at this stack's"
                                        + " /billing/webhook route. Placeholder value at creation - set the real value"
                                        + " with `aws secretsmanager put-secret-value` before relying on this stack.")
                        .build();

        // Meeting Knowledge Assistant V1: Anthropic API key for AnthropicMeetingLlmClient. Same
        // CDK-provisioned-placeholder pattern as every other secret above.
        Secret llmApiKeySecret =
                Secret.Builder.create(this, "MeetingLlmApiKeySecret")
                        .secretName(envSecretName("meeting-llm-api-key"))
                        .description(
                                "Anthropic API key for the Meeting Knowledge Assistant (Claude Haiku 4.5)."
                                        + " Placeholder value at creation - set the real value with `aws secretsmanager"
                                        + " put-secret-value` before relying on this stack.")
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

        // Web V1's aloapp-web is the first real browser client this API has ever had - every
        // earlier caller (curl, MCP adapters over stdio) never triggered browser CORS enforcement,
        // so its absence was invisible until a real browser hit it and every fetch() failed with a
        // generic network error (no console detail, since that's how CORS failures surface).
        // ALL_ORIGINS is fine at this DEV/no-real-traffic stage - CORS is a browser-side response-
        // reading restriction, not an auth boundary (the JWT Authorizer is what actually protects
        // these routes) - revisit alongside the returnUrl/successUrl/cancelUrl origin-allowlist
        // hardening already noted elsewhere before any non-DEV traffic.
        RestApi api =
                RestApi.Builder.create(this, "PlatformApi")
                        .restApiName(envName("platform-api"))
                        .defaultCorsPreflightOptions(
                                CorsOptions.builder()
                                        .allowOrigins(Cors.ALL_ORIGINS)
                                        .allowMethods(Cors.ALL_METHODS)
                                        .allowHeaders(List.of("Content-Type", "Authorization"))
                                        .build())
                        .build();

        // The four auth routes stay public - no authorizer configured, unchanged from F002.
        Resource auth = api.getRoot().addResource("api").addResource("v1").addResource("auth");
        auth.addResource("register").addMethod("POST", new LambdaIntegration(liveAlias(registerFn)));
        auth.addResource("login").addMethod("POST", new LambdaIntegration(liveAlias(loginFn)));
        auth.addResource("refresh").addMethod("POST", new LambdaIntegration(liveAlias(refreshFn)));
        auth.addResource("logout").addMethod("POST", new LambdaIntegration(liveAlias(logoutFn)));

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

        // Block C: Stripe billing. Same platform-service Lambdas as auth/setup above - provider-
        // agnostic, belongs alongside them rather than inside any one product's block. None of the
        // 4 Lambdas here validate a JWT themselves (the Authorizer already did, except the public
        // webhook route which isn't behind the Authorizer at all - see StripeWebhookLambdaHandler's
        // javadoc), so none get JWT_SIGNING_KEY_SECRET_REF, matching Stage 4's setup Lambdas.
        Map<String, String> billingEnv = new HashMap<>();
        billingEnv.put("USERS_TABLE_NAME", usersTable.getTableName());
        billingEnv.put("ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        billingEnv.put("AUDIT_TABLE_NAME", auditTable.getTableName());
        billingEnv.put("SUBSCRIPTIONS_TABLE_NAME", subscriptionsTable.getTableName());
        billingEnv.put("STRIPE_EVENTS_TABLE_NAME", stripeEventsTable.getTableName());
        // Closes a real open-redirect gap (Web V1's first live use) - AllowedRedirectOrigins fails
        // closed, so checkout/portal would reject every redirect without this. Overridable via the
        // CDK-invoker's own environment once a real deployed frontend origin exists (same
        // env-driven-not-hardcoded pattern as the Stripe Price ids below); defaults to aloapp-web's
        // local dev port so DEV testing keeps working without extra setup.
        String webAppOrigins = envOrEmpty("WEB_APP_ALLOWED_ORIGINS");
        billingEnv.put("WEB_APP_ALLOWED_ORIGINS", webAppOrigins.isBlank() ? "http://localhost:5174" : webAppOrigins);
        billingEnv.put("STRIPE_API_KEY_SECRET_REF", stripeApiKeySecret.getSecretName());
        // Deliberately NOT in the shared billingEnv (unlike the API key, which all 4 need): only
        // StripeWebhookFunction ever verifies a webhook signature, and only its role gets
        // stripeWebhookSigningSecret.grantRead below. Putting this ref in the shared map while only
        // one of the four functions holds the matching IAM grant crashed the other three at cold
        // start (PlatformDependencies eagerly resolves every secret ref it's given) - a real bug
        // found during Block C's live E2E run, fixed by scoping the env var the same way
        // JWT_SIGNING_KEY_SECRET_REF is already scoped to only the Lambdas that hold its grant.
        // Real Stripe Price ids are account-specific runtime data (C1) - not knowable at CDK-
        // authoring time, so read from the environment `cdk deploy` itself runs in, exactly like
        // nothing here ever hardcodes the real JWT signing key or Google OAuth client value either.
        // Empty until the five Products/Prices are created in the real Stripe account; until then
        // StripeProductCatalog correctly refuses every product as UNSUPPORTED_PRODUCT rather than
        // silently misbehaving - see that class's javadoc.
        billingEnv.put("STRIPE_PRICE_MAILCHIMP", envOrEmpty("STRIPE_PRICE_MAILCHIMP"));
        billingEnv.put("STRIPE_PRICE_LUSHA", envOrEmpty("STRIPE_PRICE_LUSHA"));
        billingEnv.put("STRIPE_PRICE_GMAIL", envOrEmpty("STRIPE_PRICE_GMAIL"));
        billingEnv.put("STRIPE_PRICE_MEETING", envOrEmpty("STRIPE_PRICE_MEETING"));
        billingEnv.put("STRIPE_PRICE_FULL_BUNDLE", envOrEmpty("STRIPE_PRICE_FULL_BUNDLE"));
        // GCP Terraform Infrastructure Gate / Creative Direction Gate: both standalone paid
        // products, deliberately NOT folded into FULL_BUNDLE (closed pricing decision - see
        // StripeProductCatalog's class javadoc).
        billingEnv.put("STRIPE_PRICE_GCP_TERRAFORM", envOrEmpty("STRIPE_PRICE_GCP_TERRAFORM"));
        billingEnv.put("STRIPE_PRICE_CREATIVE_DIRECTION", envOrEmpty("STRIPE_PRICE_CREATIVE_DIRECTION"));

        // snapStart=false for all 4: they make a real outbound call to api.stripe.com via
        // StripeApiGateway, and SnapStart's frozen-connection issue (see authLambda's javadoc)
        // broke exactly this path when it was briefly enabled here - confirmed live, reverted.
        Function createCheckoutSessionFn =
                authLambda("CreateCheckoutSessionFunction", "CreateCheckoutSessionLambdaHandler", billingEnv, false);
        Function manageSubscriptionProductsFn =
                authLambda("ManageSubscriptionProductsFunction", "ManageSubscriptionProductsLambdaHandler", billingEnv, false);
        Function createPortalSessionFn =
                authLambda("CreatePortalSessionFunction", "CreatePortalSessionLambdaHandler", billingEnv, false);
        Function stripeWebhookFn = authLambda("StripeWebhookFunction", "StripeWebhookLambdaHandler", billingEnv, false);
        stripeWebhookFn.addEnvironment("STRIPE_WEBHOOK_SIGNING_SECRET_REF", stripeWebhookSigningSecret.getSecretName());

        // GetSubscriptionStatus (Web V1): deliberately its OWN small env map, not billingEnv -
        // this handler never touches Stripe/StripeGateway at all (read-only DynamoDB lookups), so
        // it must never receive STRIPE_API_KEY_SECRET_REF either. Block C's first live E2E run
        // already caught this exact bug class once for the webhook signing secret ref (see the
        // scoped-env-var fix above and PlatformStackTest); reusing billingEnv wholesale here would
        // silently reintroduce it for the API key ref instead - PlatformDependencies eagerly
        // resolves every secret ref env var it's given, regardless of which handler needs it.
        Map<String, String> subscriptionStatusEnv = new HashMap<>();
        subscriptionStatusEnv.put("SUBSCRIPTIONS_TABLE_NAME", subscriptionsTable.getTableName());
        subscriptionStatusEnv.put("ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        Function getSubscriptionStatusFn =
                authLambda("GetSubscriptionStatusFunction", "GetSubscriptionStatusLambdaHandler", subscriptionStatusEnv);

        // Checkout: looks up the user's email, creates/reuses a Stripe Customer, writes the
        // pre-confirmation Subscription placeholder row.
        usersTable.grantReadData(createCheckoutSessionFn);
        subscriptionsTable.grantReadWriteData(createCheckoutSessionFn);
        auditTable.grantWriteData(createCheckoutSessionFn);
        stripeApiKeySecret.grantRead(createCheckoutSessionFn);

        // Manage products: only ever reads the existing subscription row to know current items -
        // never writes it (the webhook is the only writer once a real subscription exists).
        subscriptionsTable.grantReadData(manageSubscriptionProductsFn);
        auditTable.grantWriteData(manageSubscriptionProductsFn);
        stripeApiKeySecret.grantRead(manageSubscriptionProductsFn);

        // Portal: read-only lookup of the Stripe Customer id.
        subscriptionsTable.grantReadData(createPortalSessionFn);
        auditTable.grantWriteData(createPortalSessionFn);
        stripeApiKeySecret.grantRead(createPortalSessionFn);

        // Webhook: the only Lambda that WRITES subscriptions/entitlements for billing, and the only
        // one that needs the idempotency table and the webhook signing secret (not the API key
        // permission set the other three share - it never calls Checkout/Portal/Subscription
        // *write* endpoints itself, only Subscription *read* to resolve customer metadata and
        // reconcile products... actually it does need API key read access too, for
        // resolveUserIdForCustomer's Customer retrieval call).
        subscriptionsTable.grantReadWriteData(stripeWebhookFn);
        stripeEventsTable.grantReadWriteData(stripeWebhookFn);
        entitlementsTable.grantReadWriteData(stripeWebhookFn);
        auditTable.grantWriteData(stripeWebhookFn);
        stripeApiKeySecret.grantRead(stripeWebhookFn);
        stripeWebhookSigningSecret.grantRead(stripeWebhookFn);

        // GetSubscriptionStatus (Web V1): read-only lookup of the user's own subscription +
        // entitlements, no Stripe API call at all - no stripeApiKeySecret grant needed.
        subscriptionsTable.grantReadData(getSubscriptionStatusFn);
        entitlementsTable.grantReadData(getSubscriptionStatusFn);

        // F003: Mailchimp Lambdas. Neither validates JWTs itself or needs the signing-key secret -
        // the Authorizer already resolved userId before either of these is ever invoked.
        Map<String, String> mailchimpEnv = new HashMap<>();
        mailchimpEnv.put("APP_PLATFORM_AWS_REGION", getRegion());
        mailchimpEnv.put("APP_PLATFORM_AWS_INTEGRATIONS_TABLE_NAME", integrationsTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_USAGE_TABLE_NAME", usageTable.getTableName());
        mailchimpEnv.put("APP_PLATFORM_AWS_CATALOG_AUDIT_TABLE_NAME", auditTable.getTableName());
        // Real billing-cycle usage period (replaces the calendar-month placeholder, closing an
        // F004A-tracked gap): StripeSubscriptionUsagePeriodProvider needs the Subscriptions table.
        // Plain env var, not an APP_PLATFORM_AWS_CATALOG_* property - matches how
        // PlatformDependencies (Block C) already reads this exact name directly.
        mailchimpEnv.put("SUBSCRIPTIONS_TABLE_NAME", subscriptionsTable.getTableName());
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
            // Real billing-cycle usage period (replaces the calendar-month placeholder):
            // StripeSubscriptionUsagePeriodProvider reads the caller's Subscription for its
            // currentPeriodEnd. Read-only - this Lambda never writes a Subscription.
            subscriptionsTable.grantReadData(fn);
            auditTable.grantWriteData(fn); // write-only: these Lambdas never read their own audit trail back
            fn.addToRolePolicy(readUserSecrets);
        }

        // D5: only the import Lambda ever reads/deletes a handoff object - the export Lambda
        // (below, in the Lusha block) only ever writes one. Scoped to the lusha-exports/ prefix,
        // the one keyPrefix EphemeralS3Handoff ever uses.
        mailchimpImportFn.addEnvironment("LUSHA_MAILCHIMP_HANDOFF_BUCKET_NAME", lushaMailchimpHandoffBucket.getBucketName());
        lushaMailchimpHandoffBucket.grantRead(mailchimpImportFn, "lusha-exports/*");
        lushaMailchimpHandoffBucket.grantDelete(mailchimpImportFn, "lusha-exports/*");

        // F004: Gmail Lambdas. Same rule as Mailchimp's - no JWT parsing here, the Authorizer
        // already resolved userId (except the callback, deliberately unauthenticated - see below).
        Map<String, String> gmailEnv = new HashMap<>();
        gmailEnv.put("APP_PLATFORM_AWS_REGION", getRegion());
        gmailEnv.put("APP_PLATFORM_AWS_INTEGRATIONS_TABLE_NAME", integrationsTable.getTableName());
        gmailEnv.put("APP_PLATFORM_AWS_CATALOG_ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        gmailEnv.put("APP_PLATFORM_AWS_CATALOG_USAGE_TABLE_NAME", usageTable.getTableName());
        gmailEnv.put("APP_PLATFORM_AWS_CATALOG_AUDIT_TABLE_NAME", auditTable.getTableName());
        gmailEnv.put("SUBSCRIPTIONS_TABLE_NAME", subscriptionsTable.getTableName());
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
            subscriptionsTable.grantReadData(fn); // real billing-cycle usage period, read-only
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
                        .handler(liveAlias(authorizerFn))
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
        integrationsSetup.addMethod("POST", new LambdaIntegration(liveAlias(createSetupSessionFn)), protectedRoute);
        Resource integrationsSetupToken = integrationsSetup.addResource("{token}");
        integrationsSetupToken.addMethod("GET", new LambdaIntegration(liveAlias(setupPageFn)));
        integrationsSetupToken.addMethod("POST", new LambdaIntegration(liveAlias(completeSetupFn)));

        // Block C: Stripe billing. /billing/webhook is deliberately public - same reasoning as
        // Gmail's OAuth callback and Stage 4's setup-page routes: Stripe cannot send a Bearer
        // token, authenticity comes from signature verification inside the handler instead.
        Resource billing = api.getRoot().addResource("billing");
        billing.addResource("checkout").addMethod("POST", new LambdaIntegration(liveAlias(createCheckoutSessionFn)), protectedRoute);
        billing.addResource("products").addMethod("POST", new LambdaIntegration(liveAlias(manageSubscriptionProductsFn)), protectedRoute);
        billing.addResource("portal").addMethod("POST", new LambdaIntegration(liveAlias(createPortalSessionFn)), protectedRoute);
        billing.addResource("webhook").addMethod("POST", new LambdaIntegration(liveAlias(stripeWebhookFn)));
        billing.addResource("subscription").addMethod("GET", new LambdaIntegration(liveAlias(getSubscriptionStatusFn)), protectedRoute);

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
        lushaEnv.put("SUBSCRIPTIONS_TABLE_NAME", subscriptionsTable.getTableName());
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
        // D5: the SaaS half of the chained Lusha->Mailchimp flow - reuses the local-mode export use
        // case unchanged, then uploads the result to lushaMailchimpHandoffBucket instead of leaving
        // it in this Lambda's own /tmp (which MailchimpImportFunction, a different function, could
        // never reach). Same billing shape as search - metered, spends Lusha credits.
        Function lushaExportFn = lushaLambda("LushaExportFunction", "LushaExportLambdaHandler", lushaEnv, 60);

        for (Function fn :
                new Function[] {lushaUsageFn, lushaSearchFn, lushaRevealQuoteFn, lushaRevealFn, lushaExportFn}) {
            integrationsTable.grantReadData(fn);
            entitlementsTable.grantReadData(fn);
            auditTable.grantWriteData(fn);
            fn.addToRolePolicy(readUserSecrets);
        }
        // Only the metered business routes touch the usage counter (F005: usage/quote are
        // deliberately non-metered account-management/preview checks - see the handlers' javadoc).
        for (Function fn : new Function[] {lushaSearchFn, lushaRevealFn, lushaExportFn}) {
            usageTable.grantReadWriteData(fn);
            subscriptionsTable.grantReadData(fn); // real billing-cycle usage period, read-only
        }
        // D5: only the export Lambda ever writes a handoff object - see the Mailchimp block above
        // for the import Lambda's read+delete grant on the same prefix.
        lushaExportFn.addEnvironment("LUSHA_MAILCHIMP_HANDOFF_BUCKET_NAME", lushaMailchimpHandoffBucket.getBucketName());
        lushaMailchimpHandoffBucket.grantPut(lushaExportFn, "lusha-exports/*");

        Resource lusha = api.getRoot().addResource("lusha");
        lusha.addResource("usage").addMethod("GET", new LambdaIntegration(lushaUsageFn), protectedRoute);
        lusha.addResource("search").addMethod("POST", new LambdaIntegration(lushaSearchFn), protectedRoute);
        lusha.addResource("export").addMethod("POST", new LambdaIntegration(lushaExportFn), protectedRoute);
        Resource lushaReveal = lusha.addResource("reveal");
        lushaReveal.addResource("quote").addMethod("POST", new LambdaIntegration(lushaRevealQuoteFn), protectedRoute);
        lushaReveal.addMethod("POST", new LambdaIntegration(lushaRevealFn), protectedRoute);

        // ==================================================================================
        // Meeting Knowledge Assistant V1 (§7's target architecture): Web/MCP -> API Gateway ->
        // JWT Authorizer -> Meeting entitlement -> Meeting Lambda -> ingestion/retrieval/LLM/
        // usage/audit -> OpenSearch Serverless NextGen. Control plane stays DynamoDB
        // (meetingDocumentsTable), knowledge/RAG stays OpenSearch - never mixed (§7).
        // ==================================================================================
        Map<String, String> meetingEnv = new HashMap<>();
        meetingEnv.put("ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        meetingEnv.put("AUDIT_TABLE_NAME", auditTable.getTableName());
        meetingEnv.put("SUBSCRIPTIONS_TABLE_NAME", subscriptionsTable.getTableName());
        meetingEnv.put("MEETING_DOCUMENTS_TABLE_NAME", meetingDocumentsTable.getTableName());
        meetingEnv.put("MEETING_DOCUMENTS_BUCKET_NAME", meetingDocumentsBucket.getBucketName());
        // §4 closed decision: MEETING_MONTHLY_QUERY_LIMIT = 200, $14.99/mo - materialized as IaC,
        // same convention as Mailchimp/Gmail/Lusha's own *_MONTHLY_REQUEST_LIMIT env vars, never
        // hardcoded into business logic (EnvUsageLimitProvider fails fast if this were unset).
        meetingEnv.put("MEETING_MONTHLY_REQUEST_LIMIT", "200");

        // meetingAskFn stays at 30s even though a cold MeetingEmbeddingFunction can take up to ~90s
        // to init: API Gateway's Lambda-proxy integration has a hard, non-configurable 29s timeout
        // (confirmed via AWS docs, not something a Lambda-side timeout setting can raise), so
        // raising this past API Gateway's own ceiling would only let the Lambda keep running with
        // no caller left to receive the result. In practice the embedding container is shared by
        // ask and ingest, so a prior ingest call (which has no such ceiling - see below) keeps it
        // warm for subsequent ask calls; a cold-start ask before any ingest can still time out at
        // the API Gateway layer - see EPCC_PLAN.md's Stage 3 notes for the tracked follow-up.
        Function meetingAskFn = meetingLambda("MeetingAskFunction", "MeetingAskLambdaHandler", meetingEnv, 30, 512);
        // 60s -> 120s: ingest is S3-event-triggered (async, no API Gateway integration, so no 29s
        // ceiling) and needs room for a cold MeetingEmbeddingFunction call (up to ~90s) plus its own
        // extraction/chunking/DynamoDB work.
        Function meetingIngestFn = meetingLambda("MeetingIngestFunction", "MeetingIngestS3EventLambdaHandler", meetingEnv, 120, 1024);
        Function meetingRequestUploadFn = meetingLambda("MeetingRequestUploadFunction", "MeetingRequestUploadLambdaHandler", meetingEnv, 15, 512);
        Function meetingListDocumentsFn = meetingLambda("MeetingListDocumentsFunction", "MeetingListDocumentsLambdaHandler", meetingEnv, 15, 512);
        Function meetingDocumentStatusFn = meetingLambda("MeetingDocumentStatusFunction", "MeetingDocumentStatusLambdaHandler", meetingEnv, 15, 512);
        Function meetingDeleteDocumentFn = meetingLambda("MeetingDeleteDocumentFunction", "MeetingDeleteDocumentLambdaHandler", meetingEnv, 15, 512);

        for (Function fn :
                new Function[] {
                    meetingAskFn, meetingIngestFn, meetingRequestUploadFn, meetingListDocumentsFn, meetingDocumentStatusFn, meetingDeleteDocumentFn
                }) {
            entitlementsTable.grantReadData(fn);
            auditTable.grantWriteData(fn);
        }
        // Only /meeting/ask is a billable execution (§4) - the only Lambda that touches the usage
        // counter/billing-cycle period, same "usage/quote non-metered, business routes metered"
        // rule Lusha's own routes already established.
        usageTable.grantReadWriteData(meetingAskFn);
        subscriptionsTable.grantReadData(meetingAskFn);

        meetingDocumentsTable.grantReadWriteData(meetingRequestUploadFn);
        meetingDocumentsTable.grantReadData(meetingListDocumentsFn);
        meetingDocumentsTable.grantReadData(meetingDocumentStatusFn);
        meetingDocumentsTable.grantReadWriteData(meetingDeleteDocumentFn);
        meetingDocumentsTable.grantReadWriteData(meetingIngestFn);

        // Presigning a PUT URL requires the signer's OWN role to hold s3:PutObject - the
        // signature is only valid for an action the signing principal is itself allowed to take.
        meetingDocumentsBucket.grantPut(meetingRequestUploadFn, "meeting-documents/*");
        meetingDocumentsBucket.grantRead(meetingIngestFn, "meeting-documents/*");
        meetingDocumentsBucket.grantDelete(meetingDeleteDocumentFn, "meeting-documents/*");

        llmApiKeySecret.grantRead(meetingAskFn);
        meetingAskFn.addEnvironment("LLM_API_KEY_SECRET_REF", llmApiKeySecret.getSecretName());

        // Embedding Lambda: the existing embedding-service (docs/knowledge/current-rag-discovery.md's
        // verified intfloat/multilingual-e5-base mechanism) packaged as a container image
        // (services/embedding-service/Dockerfile.lambda, already built for exactly this - see that
        // file's own comments), reached only via a SigV4-signed (AuthType=AWS_IAM, never public)
        // Function URL - no API Gateway route, this is purely internal Lambda-to-Lambda traffic.
        DockerImageFunction meetingEmbeddingFn =
                DockerImageFunction.Builder.create(this, "MeetingEmbeddingFunction")
                        .code(
                                DockerImageCode.fromImageAsset(
                                        "../../services/embedding-service", AssetImageCodeProps.builder().file("Dockerfile.lambda").build()))
                        .architecture(Architecture.X86_64)
                        .memorySize(3008)
                        // 30s was too short for its own cold start - confirmed live via CloudWatch:
                        // the Lambda Web Adapter extension missed the platform's fixed 10s
                        // extension-ready window while sentence-transformers was still loading the
                        // baked-in model, Lambda retried init during the first invoke, and THAT
                        // attempt then hit this very 30s function timeout ("Status: timeout" at
                        // exactly 30000ms). 90s only affects cold starts - a warm container (the
                        // common case) responds in well under a second either way.
                        .timeout(Duration.seconds(90))
                        .build();
        FunctionUrl meetingEmbeddingFunctionUrl =
                meetingEmbeddingFn.addFunctionUrl(FunctionUrlOptions.builder().authType(FunctionUrlAuthType.AWS_IAM).build());
        // grantInvokeUrl() only grants lambda:InvokeFunctionUrl. As of an AWS platform change
        // (October 2025), invoking a Function URL with AuthType=AWS_IAM also requires the caller to
        // hold plain lambda:InvokeFunction on the same function - confirmed live: every ask/ingest
        // call to this Function URL was rejected with a 403 at AWS's own edge (the target Lambda's
        // CloudWatch log group never existed - rejected before invocation) until this second action
        // was added. See https://docs.aws.amazon.com/lambda/latest/dg/urls-auth.html.
        meetingEmbeddingFn.grantInvokeUrl(meetingAskFn);
        meetingEmbeddingFn.grantInvokeUrl(meetingIngestFn);
        meetingEmbeddingFn.grantInvoke(meetingAskFn);
        meetingEmbeddingFn.grantInvoke(meetingIngestFn);
        meetingAskFn.addEnvironment("EMBEDDING_FUNCTION_URL", meetingEmbeddingFunctionUrl.getUrl());
        meetingIngestFn.addEnvironment("EMBEDDING_FUNCTION_URL", meetingEmbeddingFunctionUrl.getUrl());

        // OpenSearch Serverless NextGen (§5, confirmed): shared collection + tenant-filtered
        // documents, standbyReplicas DISABLED for scale-to-zero-capable single-AZ V1 cost.
        String meetingCollectionName = envName("meeting");
        String meetingIndexName = "meeting-chunks";

        CfnSecurityPolicy meetingEncryptionPolicy =
                CfnSecurityPolicy.Builder.create(this, "MeetingOpenSearchEncryptionPolicy")
                        .name(envName("meeting-encryption"))
                        .type("encryption")
                        .policy(
                                "{\"Rules\":[{\"ResourceType\":\"collection\",\"Resource\":[\"collection/"
                                        + meetingCollectionName
                                        + "\"]}],\"AWSOwnedKey\":true}")
                        .build();
        // AllowFromPublic network access is standard for a non-VPC serverless collection reached
        // only by Lambda - data-plane requests still require a valid SigV4 signature from a
        // principal named in the data access policy below, so this does not by itself grant
        // access to anything (§17: avoids a VPC + NAT gateway, always-on infrastructure V1 does
        // not need).
        CfnSecurityPolicy meetingNetworkPolicy =
                CfnSecurityPolicy.Builder.create(this, "MeetingOpenSearchNetworkPolicy")
                        .name(envName("meeting-network"))
                        .type("network")
                        .policy(
                                "[{\"Rules\":[{\"ResourceType\":\"collection\",\"Resource\":[\"collection/"
                                        + meetingCollectionName
                                        + "\"]},{\"ResourceType\":\"dashboard\",\"Resource\":[\"collection/"
                                        + meetingCollectionName
                                        + "\"]}],\"AllowFromPublic\":true}]")
                        .build();
        CfnCollection meetingCollection =
                CfnCollection.Builder.create(this, "MeetingOpenSearchCollection")
                        .name(meetingCollectionName)
                        .type("VECTORSEARCH")
                        .standbyReplicas("DISABLED")
                        .build();
        meetingCollection.addDependency(meetingEncryptionPolicy);
        meetingCollection.addDependency(meetingNetworkPolicy);

        // Data access policy: only the three Lambdas that actually touch OpenSearch
        // (OpenSearchServerlessVectorIndexRepository) are named as principals - same
        // least-privilege discipline as every DynamoDB/S3 grant above. Ask/ingest get the full
        // index-management + document set (they create/search the index) but, like delete, NO
        // collection-level rule: every call this repository makes (_bulk, _search,
        // _delete_by_query, PUT /{index}) is an index-scoped operation, never a genuine
        // collection-level one (CreateCollectionItems et al. model collection *metadata* changes,
        // e.g. via the control plane - not what any of these do) - confirmed live: a collection-
        // level rule on ask/ingest's principal coexisting with their index-level rule produced a
        // blanket 403 on both PUT /{index} and _bulk despite the index-level rule alone already
        // granting aoss:CreateIndex/aoss:WriteDocument, while delete's principal (index-level only,
        // no collection-level rule, otherwise identical setup) authenticated and authorized fine.
        // Delete gets a narrower SECOND principal statement: DeleteDocumentUseCase.vectorIndex.
        // deleteByDocument() only ever issues POST /{index}/_delete_by_query, a pure document-plane
        // mutation, never index management - so delete's principal is granted aoss:ReadDocument +
        // aoss:WriteDocument only, no Create/Delete/UpdateIndex.
        CfnAccessPolicy meetingDataAccessPolicy =
                CfnAccessPolicy.Builder.create(this, "MeetingOpenSearchDataAccessPolicy")
                        .name(envName("meeting-data-access"))
                        .type("data")
                        .policy(
                                "[{\"Rules\":[{\"ResourceType\":\"index\",\"Resource\":[\"index/"
                                        + meetingCollectionName
                                        + "/*\"],\"Permission\":[\"aoss:CreateIndex\",\"aoss:DeleteIndex\",\"aoss:UpdateIndex\","
                                        + "\"aoss:DescribeIndex\",\"aoss:ReadDocument\",\"aoss:WriteDocument\"]}],"
                                        + "\"Principal\":[\""
                                        + meetingAskFn.getRole().getRoleArn()
                                        + "\",\""
                                        + meetingIngestFn.getRole().getRoleArn()
                                        + "\"]},"
                                        + "{\"Rules\":[{\"ResourceType\":\"index\",\"Resource\":[\"index/"
                                        + meetingCollectionName
                                        + "/*\"],\"Permission\":[\"aoss:ReadDocument\",\"aoss:WriteDocument\"]}],"
                                        + "\"Principal\":[\""
                                        + meetingDeleteDocumentFn.getRole().getRoleArn()
                                        + "\"]}]")
                        .build();
        meetingDataAccessPolicy.addDependency(meetingCollection);

        // Data access policy grants the OpenSearch-side permission; the calling Lambda's own IAM
        // role separately needs BOTH aoss:APIAccessAll AND aoss:DashboardsAccessAll on the
        // collection - both are required together per AWS's own docs ("If a principal doesn't have
        // both of these IAM permissions, they will receive 403 errors when attempting to send
        // requests to the collection", https://docs.aws.amazon.com/opensearch-service/latest/
        // developerguide/serverless-data-access.html). Confirmed live: with only APIAccessAll
        // granted, ensureIndexExists()'s PUT /{index} and the subsequent bulk index both failed
        // with a blanket 403 despite the data access policy already granting aoss:CreateIndex/
        // aoss:WriteDocument on that exact index - DashboardsAccessAll's name is misleading (it
        // sounds Dashboards-UI-specific) but AWS documents it as required for data-plane API access
        // too, not just the Dashboards UI. Neither action is itself a least-privilege lever (AOSS
        // defines no finer-grained alternative) - the actual scoping happens in the data access
        // policy above.
        PolicyStatement meetingOpenSearchApiAccess =
                PolicyStatement.Builder.create()
                        .effect(Effect.ALLOW)
                        .actions(List.of("aoss:APIAccessAll", "aoss:DashboardsAccessAll"))
                        .resources(List.of(meetingCollection.getAttrArn()))
                        .build();
        meetingAskFn.addToRolePolicy(meetingOpenSearchApiAccess);
        meetingIngestFn.addToRolePolicy(meetingOpenSearchApiAccess);
        meetingDeleteDocumentFn.addToRolePolicy(meetingOpenSearchApiAccess);

        // EMBEDDING_FUNCTION_URL stays ask/ingest-only (set above, near meetingEmbeddingFn) -
        // deliberately NOT added for meetingDeleteDocumentFn: delete never embeds anything (see
        // MeetingDependencies - embeddingProvider is only constructed when EMBEDDING_FUNCTION_URL
        // is present), only removes already-indexed chunks by documentId/userId.
        for (Function fn : new Function[] {meetingAskFn, meetingIngestFn, meetingDeleteDocumentFn}) {
            fn.addEnvironment("OPENSEARCH_COLLECTION_ENDPOINT", meetingCollection.getAttrCollectionEndpoint());
            fn.addEnvironment("OPENSEARCH_INDEX_NAME", meetingIndexName);
        }

        // §9: async ingestion, triggered by the upload itself landing in S3 - never synchronous
        // inside the upload request, so a large document can never risk the API Gateway/Lambda
        // timeout.
        meetingDocumentsBucket.addEventNotification(
                EventType.OBJECT_CREATED, new LambdaDestination(meetingIngestFn), NotificationKeyFilter.builder().prefix("meeting-documents/").build());

        Resource meeting = api.getRoot().addResource("meeting");
        Resource meetingDocuments = meeting.addResource("documents");
        meetingDocuments.addMethod("POST", new LambdaIntegration(meetingRequestUploadFn), protectedRoute);
        meetingDocuments.addMethod("GET", new LambdaIntegration(meetingListDocumentsFn), protectedRoute);
        Resource meetingDocumentById = meetingDocuments.addResource("{documentId}");
        meetingDocumentById.addMethod("GET", new LambdaIntegration(meetingDocumentStatusFn), protectedRoute);
        meetingDocumentById.addMethod("DELETE", new LambdaIntegration(meetingDeleteDocumentFn), protectedRoute);
        meeting.addResource("ask").addMethod("POST", new LambdaIntegration(meetingAskFn), protectedRoute);

        // ==================================================================================
        // GCP Terraform Infrastructure Gate (one of V1's two final new products before the freeze):
        // Web/MCP -> API Gateway -> JWT Authorizer -> GCP_TERRAFORM entitlement -> Lambda ->
        // common-gcp-terraform's deterministic catalog/validators. Stateless, no provider
        // integration (no third-party API key, no per-user secret, no integrationsTable grant),
        // same shape as Gmail's own "SaaS-only, no local mode" Lambdas. Standalone paid product
        // (closed pricing decision), deliberately NOT part of FULL_BUNDLE - see
        // StripeProductCatalog's class javadoc.
        // ==================================================================================
        Map<String, String> gcpTerraformEnv = new HashMap<>();
        gcpTerraformEnv.put("APP_PLATFORM_AWS_REGION", getRegion());
        gcpTerraformEnv.put("APP_PLATFORM_AWS_CATALOG_ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        gcpTerraformEnv.put("APP_PLATFORM_AWS_CATALOG_USAGE_TABLE_NAME", usageTable.getTableName());
        gcpTerraformEnv.put("APP_PLATFORM_AWS_CATALOG_AUDIT_TABLE_NAME", auditTable.getTableName());
        gcpTerraformEnv.put("SUBSCRIPTIONS_TABLE_NAME", subscriptionsTable.getTableName());
        // Closed usage-policy decision: GCP_TERRAFORM_MONTHLY_REQUEST_LIMIT=500, matching the other
        // standalone products' *_MONTHLY_REQUEST_LIMIT convention - materialized as IaC, never
        // hardcoded into business logic. Only validate_generated_terraform (the one metered route)
        // ever reads this - see that handler's javadoc for why the other two are non-metered.
        gcpTerraformEnv.put("GCP_TERRAFORM_MONTHLY_REQUEST_LIMIT", "500");

        Function gcpTerraformServicesFn =
                gcpTerraformLambda("GcpTerraformServicesFunction", "GetSupportedGcpServicesLambdaHandler", gcpTerraformEnv, 15);
        Function gcpTerraformValidateRequestFn =
                gcpTerraformLambda(
                        "GcpTerraformValidateRequestFunction", "ValidateGcpInfrastructureRequestLambdaHandler", gcpTerraformEnv, 15);
        Function gcpTerraformValidateTerraformFn =
                gcpTerraformLambda(
                        "GcpTerraformValidateTerraformFunction", "ValidateGeneratedTerraformLambdaHandler", gcpTerraformEnv, 30);

        for (Function fn : new Function[] {gcpTerraformServicesFn, gcpTerraformValidateRequestFn, gcpTerraformValidateTerraformFn}) {
            entitlementsTable.grantReadData(fn);
            auditTable.grantWriteData(fn);
        }
        // Only the final deliverable gate is usage-metered - see
        // ValidateGeneratedTerraformLambdaHandler's javadoc for why the other two (catalog lookup,
        // iterative completeness checks) are not.
        usageTable.grantReadWriteData(gcpTerraformValidateTerraformFn);
        subscriptionsTable.grantReadData(gcpTerraformValidateTerraformFn);

        Resource gcpTerraform = api.getRoot().addResource("gcp-terraform");
        gcpTerraform.addResource("services").addMethod("GET", new LambdaIntegration(gcpTerraformServicesFn), protectedRoute);
        gcpTerraform.addResource("validate-request").addMethod("POST", new LambdaIntegration(gcpTerraformValidateRequestFn), protectedRoute);
        gcpTerraform.addResource("validate-terraform").addMethod("POST", new LambdaIntegration(gcpTerraformValidateTerraformFn), protectedRoute);

        // ==================================================================================
        // Creative Direction / Visual Prompt Gate (the second of V1's two final new products before
        // the freeze): Web/MCP -> API Gateway -> JWT Authorizer -> CREATIVE_DIRECTION entitlement ->
        // Lambda -> common-creative-direction's deterministic catalog. Stateless, no provider
        // integration, no image generation of any kind - same shape as the GCP Terraform Gate above.
        // One tool, one Lambda: get_creative_framework is this product's only business action, so
        // unlike GCP Terraform it is metered on every call (see that handler's own javadoc).
        // Standalone paid product (closed pricing decision), deliberately NOT part of FULL_BUNDLE -
        // see StripeProductCatalog's class javadoc.
        // ==================================================================================
        Map<String, String> creativeDirectionEnv = new HashMap<>();
        creativeDirectionEnv.put("APP_PLATFORM_AWS_REGION", getRegion());
        creativeDirectionEnv.put("APP_PLATFORM_AWS_CATALOG_ENTITLEMENTS_TABLE_NAME", entitlementsTable.getTableName());
        creativeDirectionEnv.put("APP_PLATFORM_AWS_CATALOG_USAGE_TABLE_NAME", usageTable.getTableName());
        creativeDirectionEnv.put("APP_PLATFORM_AWS_CATALOG_AUDIT_TABLE_NAME", auditTable.getTableName());
        creativeDirectionEnv.put("SUBSCRIPTIONS_TABLE_NAME", subscriptionsTable.getTableName());
        // Closed usage-policy decision: CREATIVE_DIRECTION_MONTHLY_REQUEST_LIMIT=500, matching
        // GCP_TERRAFORM's own limit - materialized as IaC, never hardcoded into business logic.
        creativeDirectionEnv.put("CREATIVE_DIRECTION_MONTHLY_REQUEST_LIMIT", "500");

        Function creativeDirectionFrameworkFn =
                creativeDirectionLambda("CreativeDirectionFrameworkFunction", "GetCreativeFrameworkLambdaHandler", creativeDirectionEnv, 15);

        entitlementsTable.grantReadData(creativeDirectionFrameworkFn);
        auditTable.grantWriteData(creativeDirectionFrameworkFn);
        usageTable.grantReadWriteData(creativeDirectionFrameworkFn);
        subscriptionsTable.grantReadData(creativeDirectionFrameworkFn);

        Resource creativeDirection = api.getRoot().addResource("creative-direction");
        creativeDirection.addResource("framework").addMethod("POST", new LambdaIntegration(creativeDirectionFrameworkFn), protectedRoute);

        // Release hardening §3.3: aloapp-web's DEV hosting. Static SPA build only - no server, no
        // secrets baked in (VITE_API_BASE_URL is a public API endpoint, already the code's own
        // default - see ApiClient.ts), so this needs nothing from commonEnv/billingEnv above.
        webAppHosting();

        // Release hardening §7: minimal CloudWatch alarms - zero live monitoring existed before
        // this (confirmed via a real `aws cloudwatch describe-alarms` returning an empty list).
        // PROD preparation: every one of this stack's own Lambda functions, explicitly, so the
        // Errors/Throttles alarms stay scoped to THIS environment's functions only - required once
        // dev and prod share one AWS account (a same-account accountwide/no-dimension aggregate
        // would alarm on the OTHER environment's errors too, which defeats having separate alarms
        // at all).
        List<Function> allFunctions =
                List.of(
                        registerFn, loginFn, refreshFn, logoutFn, authorizerFn, createSetupSessionFn, setupPageFn,
                        completeSetupFn, createCheckoutSessionFn, manageSubscriptionProductsFn, createPortalSessionFn,
                        stripeWebhookFn, getSubscriptionStatusFn, mailchimpExportFn, mailchimpImportFn, gmailAccountsFn,
                        gmailMessagesFn, gmailMessageByIdFn, gmailSearchFn, gmailConnectFn, gmailDisconnectFn,
                        gmailCallbackFn, lushaUsageFn, lushaSearchFn, lushaRevealQuoteFn, lushaRevealFn, lushaExportFn,
                        meetingAskFn, meetingIngestFn, meetingRequestUploadFn, meetingListDocumentsFn,
                        meetingDocumentStatusFn, meetingDeleteDocumentFn, meetingEmbeddingFn, gcpTerraformServicesFn,
                        gcpTerraformValidateRequestFn, gcpTerraformValidateTerraformFn, creativeDirectionFrameworkFn);
        observability(api, stripeWebhookFn, allFunctions);
    }

    private Table usersTable() {
        Table table =
                Table.Builder.create(this, "UsersTable")
                        .tableName(envName("users"))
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
                        .tableName(envName("refresh-tokens"))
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
                        .tableName(envName("integrations"))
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
                .tableName(envName("entitlements"))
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
                .tableName(envName("usage"))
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
                .tableName(envName("audit"))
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
                .tableName(envName("gmail-oauth-state"))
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
                .tableName(envName("setup-sessions"))
                .partitionKey(Attribute.builder().name("tokenHash").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .timeToLiveAttribute("expiresAtEpochSecond")
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    private Table subscriptionsTable() {
        // Partition userId only - one Stripe Subscription per aloApp user (V1), multiple products
        // as Subscription Items within it (see Subscription's javadoc for why).
        return Table.Builder.create(this, "SubscriptionsTable")
                .tableName(envName("subscriptions"))
                .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    private Table stripeEventsTable() {
        // Partition eventId only - existence of the row IS the idempotency claim (C4). No native
        // TTL configured deliberately for V1: unlike the short-lived OAuth-state/setup-session
        // tables, keeping every processed webhook eventId is cheap and gives a permanent audit
        // trail of exactly which Stripe events this stack has ever applied - revisit with a TTL
        // once volume actually warrants it (see EPCC_PLAN.md's release-hardening checklist).
        return Table.Builder.create(this, "StripeEventsTable")
                .tableName(envName("stripe-events"))
                .partitionKey(Attribute.builder().name("eventId").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    /**
     * D5's ephemeral Lusha-&gt;Mailchimp handoff (see {@code EphemeralS3Handoff}): the Lusha export
     * Lambda writes here, the Mailchimp import Lambda reads and deletes - nothing else ever should.
     * No versioning, blocked public access, and a 24-hour lifecycle expiration as a backstop in
     * case a caller's own delete is skipped by a crash - this bucket must never become a store, per
     * explicit instruction. {@code autoDeleteObjects}/{@code RemovalPolicy.DESTROY} because nothing
     * here is meant to outlive the stack either.
     */
    private Bucket lushaMailchimpHandoffBucket() {
        return Bucket.Builder.create(this, "LushaMailchimpHandoffBucket")
                .blockPublicAccess(BlockPublicAccess.BLOCK_ALL)
                .encryption(BucketEncryption.S3_MANAGED)
                .removalPolicy(RemovalPolicy.DESTROY)
                .autoDeleteObjects(true)
                .lifecycleRules(
                        List.of(LifecycleRule.builder().expiration(Duration.hours(24)).enabled(true).build()))
                .build();
    }

    /**
     * Meeting V1's control-plane table for document metadata (§7/§9) - partition {@code userId},
     * sort {@code documentId}, same per-tenant-isolation-by-partition-key design as every other
     * user-scoped table in this stack. {@code RETAIN}, unlike D5's ephemeral bucket: this table's
     * rows are meant to persist for the lifetime of a user's documents.
     */
    private Table meetingDocumentsTable() {
        return Table.Builder.create(this, "MeetingDocumentsTable")
                .tableName(envName("meeting-documents"))
                .partitionKey(Attribute.builder().name("userId").type(AttributeType.STRING).build())
                .sortKey(Attribute.builder().name("documentId").type(AttributeType.STRING).build())
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    /**
     * Meeting V1's original-document store (§10: retained for V1, to allow reindex/recovery -
     * unlike D5's deliberately ephemeral handoff bucket, this one is meant to persist). Private,
     * encrypted, no public access, no presigned-GET/permanent-public-URL path exists anywhere in
     * this codebase for it. {@code RETAIN} - never silently destroy real user documents via
     * {@code cdk destroy}.
     */
    private Bucket meetingDocumentsBucket() {
        return Bucket.Builder.create(this, "MeetingDocumentsBucket")
                .blockPublicAccess(BlockPublicAccess.BLOCK_ALL)
                .encryption(BucketEncryption.S3_MANAGED)
                .removalPolicy(RemovalPolicy.RETAIN)
                .build();
    }

    /** Real Stripe Price ids come from the `cdk deploy` invoker's own environment - never hardcoded (see the billingEnv comment above). */
    private String envOrEmpty(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value;
    }

    /**
     * Environment-aware physical resource name for anything using the bare {@code "aloapp-<base>"}
     * pattern (tables, the OpenSearch collection/policies, the API Gateway name, alarm names).
     * {@code dev} is deliberately unchanged from every name this stack has always used - this
     * split must never rename an already-deployed DEV resource. {@code prod} gets a parallel,
     * clearly-distinguishable name - the actual isolation mechanism now that dev/prod share one
     * AWS account, not just operator clarity.
     */
    private String envName(String base) {
        return "prod".equals(environment) ? "aloapp-prod-" + base : "aloapp-" + base;
    }

    /**
     * Environment-aware Secrets Manager name for the platform-wide (not per-user) placeholder
     * secrets. Same dev-unchanged/prod-parallel rule as {@link #envName}.
     */
    private String envSecretName(String base) {
        return "prod".equals(environment) ? "aloapp/prod/platform/" + base : "aloapp/platform/" + base;
    }

    private Function authLambda(String id, String handlerSimpleClassName, Map<String, String> env) {
        return authLambda(id, handlerSimpleClassName, env, true);
    }

    /**
     * @param snapStart Real bug found live, right after first enabling this unconditionally:
     *     SnapStart snapshots the JVM's live state, including any already-established outbound
     *     TLS/HTTP connections - restoring that snapshot into a new execution environment does NOT
     *     transparently re-negotiate those connections. {@code StripeApiGateway}'s real outbound
     *     call to api.stripe.com started failing (empty/malformed 500s, no application-level
     *     exception logged - the failure never reached our own exception handling) the moment
     *     SnapStart was enabled for the 4 Lambdas that call Stripe, while GetSubscriptionStatusFunction
     *     (DynamoDB-only, via the AWS SDK's own SnapStart-aware clients) kept working fine. The
     *     correct fix is AWS's Runtime Hooks API ({@code beforeCheckpoint}/{@code afterRestore}) to
     *     force a fresh StripeClient after every restore, which needs a newer aws-lambda-java-core
     *     than this project currently depends on (1.4.0 predates it) - real enough scope to do
     *     deliberately, not bundled into this fix. Until then, SnapStart is deliberately OFF for
     *     CreateCheckoutSessionFunction/ManageSubscriptionProductsFunction/CreatePortalSessionFunction/
     *     StripeWebhookFunction specifically, and stays ON for everything else (auth, Authorizer,
     *     setup, GetSubscriptionStatusFunction) - covers the actual reported complaint (Dashboard
     *     load latency, driven by GetSubscriptionStatusFunction + AuthorizerFunction) without the
     *     confirmed-broken Stripe path.
     */
    private Function authLambda(String id, String handlerSimpleClassName, Map<String, String> env, boolean snapStart) {
        Function.Builder builder =
                Function.Builder.create(this, id)
                        .runtime(Runtime.JAVA_17)
                        .handler("com.cead.platform.lambda." + handlerSimpleClassName + "::handleRequest")
                        .code(Code.fromAsset(PLATFORM_LAMBDA_JAR_PATH))
                        // 512 -> 1024: Web V1's first real browser use measured ~7s to load the
                        // dashboard - CloudWatch showed ~4.3-4.7s cold-start Duration on
                        // GetSubscriptionStatusFunction alone (2.0-2.2s Init + the rest), compounding
                        // with AuthorizerFunction's own cold start on the same request (API Gateway
                        // calls it first, sequentially). Lambda memory scales CPU proportionally, so
                        // this is the standard, low-risk lever for Java cold-start latency - same
                        // code, more resources, no logic change. Applies to every platform-service
                        // Lambda (auth/billing/setup) since they all share this helper; Mailchimp/
                        // Gmail/Lusha are untouched (not implicated in this report).
                        .memorySize(1024)
                        .timeout(Duration.seconds(15))
                        .environment(env);
        if (snapStart) {
            // Requires invoking through a published Version/Alias, never $LATEST - see liveAlias()
            // below, applied at every call site that registers a route/authorizer.
            builder = builder.snapStart(SnapStartConf.ON_PUBLISHED_VERSIONS);
        }
        return builder.build();
    }

    /**
     * SnapStart only activates for invocations through a published Version/Alias, never
     * {@code $LATEST} - every route/authorizer registration below uses this alias, not the bare
     * Function, so every deploy's new code gets a new Version and the alias moves to point at it.
     * IAM grants still target the underlying Function (the execution role is shared across
     * versions/aliases, unaffected by which one is invoked).
     */
    private Alias liveAlias(Function fn) {
        return Alias.Builder.create(this, fn.getNode().getId() + "Alias")
                .aliasName("live")
                .version(fn.getCurrentVersion())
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

    private Function meetingLambda(String id, String handlerSimpleClassName, Map<String, String> env, int timeoutSeconds, int memoryMb) {
        return Function.Builder.create(this, id)
                .runtime(Runtime.JAVA_17)
                .handler("com.cead.meeting.lambda." + handlerSimpleClassName + "::handleRequest")
                .code(Code.fromAsset(MEETING_LAMBDA_JAR_PATH))
                .memorySize(memoryMb)
                .timeout(Duration.seconds(timeoutSeconds))
                .environment(env)
                .build();
    }

    private Function gcpTerraformLambda(String id, String handlerSimpleClassName, Map<String, String> env, int timeoutSeconds) {
        return Function.Builder.create(this, id)
                .runtime(Runtime.JAVA_17)
                .handler("com.cead.gcpterraform.lambda." + handlerSimpleClassName + "::handleRequest")
                .code(Code.fromAsset(GCP_TERRAFORM_LAMBDA_JAR_PATH))
                .memorySize(512)
                .timeout(Duration.seconds(timeoutSeconds))
                .environment(env)
                .build();
    }

    private Function creativeDirectionLambda(String id, String handlerSimpleClassName, Map<String, String> env, int timeoutSeconds) {
        return Function.Builder.create(this, id)
                .runtime(Runtime.JAVA_17)
                .handler("com.cead.creativedirection.lambda." + handlerSimpleClassName + "::handleRequest")
                .code(Code.fromAsset(CREATIVE_DIRECTION_LAMBDA_JAR_PATH))
                .memorySize(512)
                .timeout(Duration.seconds(timeoutSeconds))
                .environment(env)
                .build();
    }

    /**
     * Web V1 DEV hosting (§3.3): private S3 bucket + CloudFront (Origin Access Control, never the
     * legacy OAI or a public bucket - the bucket itself stays fully private, CloudFront is the only
     * principal that can ever read from it). HTTPS-only, default root object {@code index.html},
     * and both 403 (CloudFront's own response when a private bucket denies a request for a path
     * that doesn't exist, e.g. a client-side route like {@code /some/deep/link}) and 404 are mapped
     * back to {@code index.html} with a 200 - required for a client-side-routed SPA to work at all,
     * even though this particular SPA has no router yet (App.tsx's own screen toggle is in-memory
     * state, not a URL) - a plain refresh on any path other than {@code /} would otherwise 403.
     *
     * <p>{@code DESTROY}/{@code autoDeleteObjects(true)} on the bucket: unlike every other bucket/
     * table in this stack, nothing stored here is irreplaceable user data - it's a build artifact,
     * regenerated by {@code npm run build} and re-synced by every {@code BucketDeployment} run. No
     * secret is ever baked into the build - {@code VITE_API_BASE_URL} is a public API endpoint,
     * already the code's own compiled-in default (see {@code ApiClient.ts}), not a credential.
     */
    private void webAppHosting() {
        Bucket webAppBucket =
                Bucket.Builder.create(this, "WebAppBucket")
                        .blockPublicAccess(BlockPublicAccess.BLOCK_ALL)
                        .encryption(BucketEncryption.S3_MANAGED)
                        .removalPolicy(RemovalPolicy.DESTROY)
                        .autoDeleteObjects(true)
                        .build();

        IOrigin webAppOrigin = S3BucketOrigin.withOriginAccessControl(webAppBucket);

        Distribution webAppDistribution =
                Distribution.Builder.create(this, "WebAppDistribution")
                        .defaultBehavior(
                                BehaviorOptions.builder()
                                        .origin(webAppOrigin)
                                        .viewerProtocolPolicy(ViewerProtocolPolicy.REDIRECT_TO_HTTPS)
                                        .build())
                        .defaultRootObject("index.html")
                        .errorResponses(
                                List.of(
                                        ErrorResponse.builder()
                                                .httpStatus(403)
                                                .responseHttpStatus(200)
                                                .responsePagePath("/index.html")
                                                .build(),
                                        ErrorResponse.builder()
                                                .httpStatus(404)
                                                .responseHttpStatus(200)
                                                .responsePagePath("/index.html")
                                                .build()))
                        .build();

        // Reasonable default caching (§3.3): BucketDeployment.Source.asset's default cache-control
        // is CloudFront/S3's own default (no explicit max-age) - fine for a low-traffic DEV site;
        // revisit with real Cache-Control headers (immutable hashed assets vs. short-TTL
        // index.html) only once real production traffic justifies the added complexity (§14).
        // distribution+distributionPaths invalidates the whole CloudFront cache on every deploy, so
        // a stale index.html is never served after a fresh sync.
        BucketDeployment.Builder.create(this, "WebAppDeployment")
                .sources(List.of(Source.asset(WEB_APP_DIST_PATH)))
                .destinationBucket(webAppBucket)
                .distribution(webAppDistribution)
                .distributionPaths(List.of("/*"))
                .build();

        CfnOutput.Builder.create(this, "WebAppUrl")
                .description("aloapp-web " + environment.toUpperCase() + " URL (S3 + CloudFront, §3.3)")
                .value("https://" + webAppDistribution.getDistributionDomainName())
                .build();
    }

    /**
     * Release hardening §7 + PROD preparation: minimal, zero-cost monitoring - no {@code
     * alarmActions} (no SNS topic/email wired up yet, deliberately deferred to production
     * acceptance per §14), so these cost nothing beyond the alarm resources themselves and are
     * visible via the console or {@code aws cloudwatch describe-alarms}/{@code
     * describe-alarm-history}. The mega-directive's own four named categories, but Lambda Errors/
     * Throttles are each chunked into ceil(functionCount/10) Math-Expression alarms scoped to only
     * this environment's own functions (see {@link #chunkedLambdaAlarm}) - not one alarm per
     * function (34 functions x 2 metrics would be 68 near-identical alarms) and not a bare
     * account-wide aggregate either (that would mix dev's and prod's errors together now that they
     * share one AWS account).
     */
    private void observability(RestApi api, Function stripeWebhookFn, List<Function> allFunctions) {
        // PROD preparation: dev and prod now share one AWS account (closed decision - separate
        // resources, same account), so a no-FunctionName-dimension "account-wide" Errors/Throttles
        // metric would silently mix both environments' errors into one number - the OTHER
        // environment's bug would trip THIS environment's alarm. Fixed with MathExpressions summing
        // THIS stack's own functions' own Errors/Throttles metric by name - genuinely scoped to
        // this environment only. Chunked into groups of at most 10: CloudWatch hard-rejects a Math
        // Expression alarm with more than 10 individual metrics (confirmed live via a real
        // ValidationError on the first attempt at one 33-metric expression) - with 33 functions
        // that means 4 Errors + 4 Throttles alarms per environment, not 1 of each, but still far
        // short of one alarm per function (33 x 2 = 66).
        //
        // Threshold 5 (not 1) on Errors specifically: JwtLambdaAuthorizerHandler denies by
        // THROWING (API Gateway's own documented convention for a TOKEN authorizer to signal a
        // 401 - see that handler's javadoc), which counts as a Lambda "Error" in CloudWatch even
        // though it's completely correct behavior for every rejected/expired/malformed token.
        // Confirmed live: a single deliberately-invalid-token test call tripped an earlier version
        // of this alarm into ALARM state at threshold=1 - a threshold that low would fire on the
        // first unauthenticated request anyone (or any scanner) ever sends, making the alarm noise,
        // not signal. 5 in one 5-minute window is still fast to catch a real elevated error rate
        // while tolerating ordinary auth-rejection traffic.
        chunkedLambdaAlarm("Errors", allFunctions, 5, "5+ errors in 5 minutes across this environment's own functions (part %d/%d) - tolerates ordinary auth-rejection throws.");
        chunkedLambdaAlarm("Throttles", allFunctions, 1, "Any of this environment's own Lambda functions was throttled in the last 5 minutes (part %d/%d).");

        Alarm.Builder.create(this, "ApiGateway5xxAlarm")
                .alarmName(envName("apigateway-5xx"))
                .alarmDescription("PlatformApi (aloapp-platform-api) returned a 5xx in the last 5 minutes.")
                .metric(
                        Metric.Builder.create()
                                .namespace("AWS/ApiGateway")
                                .metricName("5XXError")
                                .dimensionsMap(Map.of("ApiName", api.getRestApiName()))
                                .statistic("Sum")
                                .period(Duration.minutes(5))
                                .build())
                .threshold(1)
                .evaluationPeriods(1)
                .comparisonOperator(ComparisonOperator.GREATER_THAN_OR_EQUAL_TO_THRESHOLD)
                .treatMissingData(TreatMissingData.NOT_BREACHING)
                .build();

        // Called out separately from the aggregate Lambda Errors alarm above because a silent
        // billing-sync failure (a webhook event that never gets applied) is a distinct, higher-
        // priority failure mode than a generic product-Lambda error - worth its own clear signal.
        Alarm.Builder.create(this, "StripeWebhookFailuresAlarm")
                .alarmName(envName("stripe-webhook-errors"))
                .alarmDescription("StripeWebhookFunction errored in the last 5 minutes - Stripe subscription state may be out of sync.")
                .metric(
                        Metric.Builder.create()
                                .namespace("AWS/Lambda")
                                .metricName("Errors")
                                .dimensionsMap(Map.of("FunctionName", stripeWebhookFn.getFunctionName()))
                                .statistic("Sum")
                                .period(Duration.minutes(5))
                                .build())
                .threshold(1)
                .evaluationPeriods(1)
                .comparisonOperator(ComparisonOperator.GREATER_THAN_OR_EQUAL_TO_THRESHOLD)
                .treatMissingData(TreatMissingData.NOT_BREACHING)
                .build();
    }

    /**
     * One environment-scoped {@code metricName} (Errors/Throttles) alarm per chunk of at most 10
     * functions - see {@link #observability}'s own comment for why chunking is required at all
     * (CloudWatch's own 10-metrics-per-Math-Expression-alarm limit).
     */
    private void chunkedLambdaAlarm(String metricName, List<Function> functions, int threshold, String descriptionTemplate) {
        int chunkSize = 10;
        int chunkCount = (functions.size() + chunkSize - 1) / chunkSize;
        for (int chunk = 0; chunk < chunkCount; chunk++) {
            int start = chunk * chunkSize;
            int end = Math.min(start + chunkSize, functions.size());
            Map<String, IMetric> metrics = new HashMap<>();
            StringBuilder expression = new StringBuilder();
            for (int i = start; i < end; i++) {
                String key = "m" + i;
                Map<String, String> dims = Map.of("FunctionName", functions.get(i).getFunctionName());
                metrics.put(
                        key,
                        Metric.Builder.create()
                                .namespace("AWS/Lambda")
                                .metricName(metricName)
                                .dimensionsMap(dims)
                                .statistic("Sum")
                                .period(Duration.minutes(5))
                                .build());
                if (expression.length() > 0) {
                    expression.append('+');
                }
                expression.append(key);
            }
            String partSuffix = chunkCount > 1 ? "-" + (chunk + 1) : "";
            Alarm.Builder.create(this, "Lambda" + metricName + "Alarm" + (chunk + 1))
                    .alarmName(envName("lambda-" + metricName.toLowerCase(Locale.ROOT) + partSuffix))
                    .alarmDescription(String.format(descriptionTemplate, chunk + 1, chunkCount))
                    .metric(MathExpression.Builder.create().expression(expression.toString()).usingMetrics(metrics).period(Duration.minutes(5)).build())
                    .threshold(threshold)
                    .evaluationPeriods(1)
                    .comparisonOperator(ComparisonOperator.GREATER_THAN_OR_EQUAL_TO_THRESHOLD)
                    .treatMissingData(TreatMissingData.NOT_BREACHING)
                    .build();
        }
    }
}
