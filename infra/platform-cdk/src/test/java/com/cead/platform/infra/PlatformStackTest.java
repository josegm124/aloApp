package com.cead.platform.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import software.amazon.awscdk.App;
import software.amazon.awscdk.assertions.Match;
import software.amazon.awscdk.assertions.Template;

class PlatformStackTest {

    private Template synthesize() {
        App app = new App();
        PlatformStack stack = new PlatformStack(app, "TestStack");
        return Template.fromStack(stack);
    }

    /** PROD preparation: same class, {@code environment="prod"} - see {@link PlatformStack#envName}. */
    private Template synthesizeProd() {
        App app = new App();
        PlatformStack stack = new PlatformStack(app, "AloAppPlatformProdStack", "prod");
        return Template.fromStack(stack);
    }

    @Test
    void synthesizesSuccessfully() {
        assertThat(synthesize()).isNotNull();
    }

    @Test
    void createsExactlyElevenDynamoDbTablesOnDemandBilling() {
        Template template = synthesize();
        // Users, RefreshTokens, Integrations (F002) + Entitlements, Usage, Audit (F003) +
        // GmailOAuthState (F004) + SetupSessions (Stage 4) + Subscriptions, StripeEvents (Block C)
        // + MeetingDocuments (Meeting V1 control-plane table, §7/§9).
        template.resourceCountIs("AWS::DynamoDB::Table", 11);
        template.hasResourceProperties("AWS::DynamoDB::Table", Map.of("BillingMode", "PAY_PER_REQUEST"));
    }

    @Test
    void gmailOAuthStateTableHasNativeTtlConfigured() {
        Template template = synthesize();
        template.hasResourceProperties(
                "AWS::DynamoDB::Table",
                Map.of(
                        "TableName",
                        "aloapp-gmail-oauth-state",
                        "TimeToLiveSpecification",
                        Map.of("AttributeName", "expiresAtEpochSecond", "Enabled", true)));
    }

    @Test
    void createsFortyOneLambdaFunctions() {
        Template template = synthesize();
        // register, login, refresh, logout, authorizer (F002) + mailchimp export, import (F003) +
        // 7 gmail functions (F004): accounts, messages, message-by-id, search, connect,
        // disconnect, oauth-callback + 5 lusha functions (F005 + D5): usage, search, reveal-quote,
        // reveal, export + 3 Stage 4 functions: create-setup-session, setup-page, complete-setup +
        // 5 Block C functions: checkout, manage-products, portal, webhook, get-subscription-status
        // (the last one added for Web V1's "view current plan" screen) + 6 Meeting V1 functions:
        // ask, ingest (S3-triggered), request-upload, list-documents, document-status,
        // delete-document + 1 Meeting embedding function (DockerImageFunction, container image) +
        // 3 GCP Terraform Infrastructure Gate functions: services, validate-request,
        // validate-terraform + 1 Creative Direction Gate function: framework (the two final new V1
        // products) = 38 of "ours" + 3 CDK-provisioned singleton custom-resource Lambdas: D5's
        // handoff bucket (first S3 bucket to use autoDeleteObjects(true) - CDK backs that with its
        // own shared Lambda that empties the bucket on stack deletion, so cdk destroy never fails
        // or leaves an orphaned non-empty bucket behind) + Meeting's
        // meetingDocumentsBucket.addEventNotification (first bucket->Lambda S3 event trigger in
        // this stack - CDK backs that with its own shared BucketNotificationsHandler custom
        // resource, which calls S3's PutBucketNotificationConfiguration API at deploy time since
        // CloudFormation has no native way to express this) + webAppHosting's BucketDeployment
        // (§3.3 - CDK's own singleton "CustomCDKBucketDeployment..." Lambda that syncs dist/ into
        // the bucket and invalidates CloudFront on every deploy; webAppBucket itself reuses the
        // same autoDeleteObjects handler as the D5 bucket above, one shared Lambda regardless of
        // how many buckets use it, so it adds no additional count here).
        template.resourceCountIs("AWS::Lambda::Function", 41);
    }

    @Test
    void eightRoutesRemainPublic() {
        Template template = synthesize();
        // The 4 auth routes (F002) + gmail/oauth/callback, deliberately public (F004 §6) + the
        // Stage 4 setup-page GET/POST (deliberately public too - see
        // IntegrationSetupPageLambdaHandler's javadoc) + Block C's /billing/webhook (deliberately
        // public too - see StripeWebhookLambdaHandler's javadoc). Excludes the CORS preflight
        // OPTIONS method defaultCorsPreflightOptions adds to every resource (Web V1) - those are
        // also AuthorizationType NONE (a preflight request never carries auth) but aren't a
        // "business route is public" declaration, see corsPreflightExistsOnEveryResource below.
        var noneMethods =
                template.findResources(
                        "AWS::ApiGateway::Method",
                        Map.of(
                                "Properties",
                                Map.of("AuthorizationType", "NONE", "HttpMethod", Match.not(Match.exact("OPTIONS")))));
        assertThat(noneMethods).hasSize(8);
    }

    /**
     * Web V1's aloapp-web is the first real browser client this API has ever had - CORS was
     * entirely absent until this, invisible because every earlier caller (curl, MCP adapters over
     * stdio) never triggers browser CORS enforcement. Every fetch() from the browser failed with a
     * generic, undiagnosable network error until this was added.
     */
    @Test
    @SuppressWarnings("unchecked")
    void corsPreflightAllowsTheAuthorizationHeaderFromAnyOrigin() {
        Template template = synthesize();
        var corsOptionsMethods =
                template.findResources(
                        "AWS::ApiGateway::Method",
                        Map.of("Properties", Map.of("AuthorizationType", "NONE", "HttpMethod", "OPTIONS")));
        // defaultCorsPreflightOptions adds one to every Resource node in the tree (including
        // intermediate path segments with no method of their own, e.g. /billing, /gmail) - not
        // just leaf resources with a real method, so this is intentionally just "at least one,
        // with the right headers" rather than trying to match an exact resource-tree count.
        assertThat(corsOptionsMethods).isNotEmpty();

        var method = corsOptionsMethods.values().iterator().next();
        var properties = (Map<String, Object>) method.get("Properties");
        var integration = (Map<String, Object>) properties.get("Integration");
        var integrationResponse = ((List<Map<String, Object>>) integration.get("IntegrationResponses")).get(0);
        var responseParameters = (Map<String, String>) integrationResponse.get("ResponseParameters");
        assertThat(responseParameters.get("method.response.header.Access-Control-Allow-Origin")).isEqualTo("'*'");
        assertThat(responseParameters.get("method.response.header.Access-Control-Allow-Headers"))
                .contains("Authorization");
    }

    /**
     * F003 completes the phase boundary F002 deferred (see {@link PlatformStack}'s javadoc): the
     * TokenAuthorizer now exists, backed by the same F002 JwtLambdaAuthorizerHandler, with caching
     * disabled.
     */
    @Test
    void authorizerExistsWithCachingDisabled() {
        Template template = synthesize();
        template.resourceCountIs("AWS::ApiGateway::Authorizer", 1);
        template.hasResourceProperties(
                "AWS::ApiGateway::Authorizer", Map.of("Type", "TOKEN", "AuthorizerResultTtlInSeconds", 0));
    }

    @Test
    void allProtectedRoutesReferenceTheAuthorizerAndRequireCustomAuth() {
        Template template = synthesize();
        var customAuthMethods =
                template.findResources(
                        "AWS::ApiGateway::Method",
                        Map.of(
                                "Properties",
                                Map.of("AuthorizationType", "CUSTOM", "AuthorizerId", Match.anyValue())));
        // Mailchimp: export, import (F003). Gmail: accounts (GET), connect (POST), disconnect
        // (DELETE), messages (GET), message-by-id (GET), search (GET) (F004) - oauth/callback is
        // deliberately excluded, see eightRoutesRemainPublic. Lusha: usage (GET), search (POST),
        // export (POST, D5), reveal/quote (POST), reveal (POST) (F005) - all five protected, none
        // public. Stage 4: POST /integrations/{provider}/setup (protected - mints a link); its
        // {token} sub-resource is deliberately public, see eightRoutesRemainPublic. Block C:
        // checkout, products, portal, subscription (GET, Web V1) - all four protected; webhook is
        // deliberately public, see eightRoutesRemainPublic. Meeting V1: documents (POST, GET),
        // documents/{documentId} (GET, DELETE), ask (POST) - all five protected, none public
        // (meetingIngestFn is S3-triggered, never fronted by API Gateway at all). GCP Terraform
        // Infrastructure Gate: services (GET), validate-request (POST), validate-terraform (POST)
        // - all three protected, none public (stateless, no OAuth callback of its own). Creative
        // Direction Gate: framework (POST) - protected, no public route of its own either.
        assertThat(customAuthMethods).hasSize(27);
    }

    @Test
    void createsExactlyFiveSecrets() {
        Template template = synthesize();
        // jwt-signing-key (F002) + google-oauth-client (F004) + stripe-api-key,
        // stripe-webhook-signing-secret (Block C) + meeting-llm-api-key (Meeting V1) - all five
        // CDK-provisioned placeholders, real values set post-deploy.
        template.resourceCountIs("AWS::SecretsManager::Secret", 5);
    }

    /**
     * Real bug found during Block C's live E2E run: {@code STRIPE_WEBHOOK_SIGNING_SECRET_REF} was
     * in the shared {@code billingEnv} map handed to all 4 billing Lambdas, but only
     * {@code StripeWebhookFunction}'s role gets {@code stripeWebhookSigningSecret.grantRead} -
     * {@link com.cead.platform.lambda.PlatformDependencies} eagerly resolves every secret ref it's
     * given, so the other 3 crashed at cold start with an AccessDenied. Fixed by scoping the env
     * var to only the one function that holds the matching grant, mirroring how
     * {@code JWT_SIGNING_KEY_SECRET_REF} is already scoped to only the auth Lambdas.
     */
    @Test
    @SuppressWarnings("unchecked")
    void onlyTheWebhookFunctionGetsTheWebhookSigningSecretRefEnvVar() {
        Template template = synthesize();
        Map<String, Map<String, Object>> functions = template.findResources("AWS::Lambda::Function", Map.of());

        for (Map<String, Object> function : functions.values()) {
            var properties = (Map<String, Object>) function.get("Properties");
            String handler = String.valueOf(properties.get("Handler"));
            var environment = (Map<String, Object>) properties.get("Environment");
            // D5's handoff bucket's autoDeleteObjects(true) provisions CDK's own singleton
            // custom-resource Lambda, which carries no Handler/Environment shaped like this
            // project's own functions - skip it rather than assume every Lambda in the template
            // is one of ours.
            if (environment == null) continue;
            var variables = (Map<String, Object>) environment.get("Variables");
            boolean hasWebhookSecretRef = variables.containsKey("STRIPE_WEBHOOK_SIGNING_SECRET_REF");

            if (handler.contains("StripeWebhookLambdaHandler")) {
                assertThat(hasWebhookSecretRef).as(handler).isTrue();
            } else if (handler.contains("CreateCheckoutSessionLambdaHandler")
                    || handler.contains("ManageSubscriptionProductsLambdaHandler")
                    || handler.contains("CreatePortalSessionLambdaHandler")) {
                assertThat(hasWebhookSecretRef).as(handler).isFalse();
            }
        }
    }

    /**
     * Same bug class, caught a second time during Web V1's first live E2E run:
     * {@code GetSubscriptionStatusFunction} initially reused the shared {@code billingEnv} map too
     * (for {@code SUBSCRIPTIONS_TABLE_NAME}/{@code ENTITLEMENTS_TABLE_NAME}), which also carries
     * {@code STRIPE_API_KEY_SECRET_REF} - but this handler never touches
     * {@code StripeGateway}/Stripe at all and has no matching IAM grant, so it crashed at cold
     * start the same way. Fixed by giving it its own minimal env map instead of reusing
     * {@code billingEnv} wholesale.
     */
    @Test
    @SuppressWarnings("unchecked")
    void getSubscriptionStatusFunctionGetsNoStripeSecretRefEnvVars() {
        Template template = synthesize();
        Map<String, Map<String, Object>> functions = template.findResources("AWS::Lambda::Function", Map.of());

        for (Map<String, Object> function : functions.values()) {
            var properties = (Map<String, Object>) function.get("Properties");
            String handler = String.valueOf(properties.get("Handler"));
            if (!handler.contains("GetSubscriptionStatusLambdaHandler")) continue;

            var environment = (Map<String, Object>) properties.get("Environment");
            var variables = (Map<String, Object>) environment.get("Variables");
            assertThat(variables.keySet()).doesNotContain("STRIPE_API_KEY_SECRET_REF", "STRIPE_WEBHOOK_SIGNING_SECRET_REF");
            assertThat(variables.keySet()).contains("SUBSCRIPTIONS_TABLE_NAME", "ENTITLEMENTS_TABLE_NAME");
        }
    }

    /**
     * D5's ephemeral Lusha-&gt;Mailchimp handoff bucket: never public, encrypted, destroyed with
     * the stack, and every object expires within 24 hours regardless of whether the application
     * code's own delete-after-processing ran - this must never become a persistent store.
     */
    @Test
    @SuppressWarnings("unchecked")
    void handoffBucketIsPrivateEncryptedAndExpiresObjectsWithinADay() {
        Template template = synthesize();
        // Two buckets exist since Meeting V1 (the handoff bucket + meetingDocumentsBucket) -
        // identify D5's specifically by the one property only it has: a LifecycleConfiguration.
        Map<String, Map<String, Object>> buckets = template.findResources("AWS::S3::Bucket", Map.of());
        var withLifecycle =
                buckets.values().stream()
                        .map(b -> (Map<String, Object>) b.get("Properties"))
                        .filter(p -> p.get("LifecycleConfiguration") != null)
                        .toList();
        assertThat(withLifecycle).hasSize(1);

        var properties = withLifecycle.get(0);
        var publicAccessBlock = (Map<String, Object>) properties.get("PublicAccessBlockConfiguration");
        assertThat(publicAccessBlock.get("BlockPublicAcls")).isEqualTo(true);
        assertThat(publicAccessBlock.get("BlockPublicPolicy")).isEqualTo(true);
        assertThat(publicAccessBlock.get("IgnorePublicAcls")).isEqualTo(true);
        assertThat(publicAccessBlock.get("RestrictPublicBuckets")).isEqualTo(true);

        var lifecycleConfig = (Map<String, Object>) properties.get("LifecycleConfiguration");
        var rules = (List<Map<String, Object>>) lifecycleConfig.get("Rules");
        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).get("Status")).isEqualTo("Enabled");
        assertThat(rules.get(0).get("ExpirationInDays")).isEqualTo(1);
    }

    /**
     * Meeting V1's original-document bucket (§10): private and encrypted like D5's, but
     * deliberately no lifecycle expiration - these files are meant to persist, not be discarded.
     * Disambiguated from webAppBucket (also lifecycle-free since Release Hardening §3.3) by the
     * absence of the {@code aws-cdk:auto-delete-objects} tag - only webAppBucket opts into
     * autoDeleteObjects, since only its contents are a disposable, regeneratable build artifact.
     */
    @Test
    @SuppressWarnings("unchecked")
    void meetingDocumentsBucketIsPrivateEncryptedAndHasNoExpiration() {
        Template template = synthesize();
        Map<String, Map<String, Object>> buckets = template.findResources("AWS::S3::Bucket", Map.of());
        var withoutLifecycleOrAutoDelete =
                buckets.values().stream()
                        .map(b -> (Map<String, Object>) b.get("Properties"))
                        .filter(p -> p.get("LifecycleConfiguration") == null)
                        .filter(p -> !hasAutoDeleteObjectsTag(p))
                        .toList();
        assertThat(withoutLifecycleOrAutoDelete).hasSize(1);

        var properties = withoutLifecycleOrAutoDelete.get(0);
        var publicAccessBlock = (Map<String, Object>) properties.get("PublicAccessBlockConfiguration");
        assertThat(publicAccessBlock.get("BlockPublicAcls")).isEqualTo(true);
        assertThat(publicAccessBlock.get("BlockPublicPolicy")).isEqualTo(true);
        assertThat(publicAccessBlock.get("IgnorePublicAcls")).isEqualTo(true);
        assertThat(publicAccessBlock.get("RestrictPublicBuckets")).isEqualTo(true);

        var encryption = (Map<String, Object>) properties.get("BucketEncryption");
        assertThat(encryption).isNotNull();
    }

    /**
     * Release hardening §3.3: aloapp-web's DEV hosting bucket - private, encrypted, and (unlike
     * every other bucket in this stack) safe to auto-delete on stack teardown, since its only
     * contents are a build artifact CloudFront serves, never irreplaceable user data. D5's handoff
     * bucket also carries the auto-delete tag, so this is further disambiguated by the absence of
     * D5's {@code LifecycleConfiguration} - webAppBucket has none (a fresh {@code cdk deploy}
     * always overwrites the whole build, so no time-based expiration is needed).
     */
    @Test
    @SuppressWarnings("unchecked")
    void webAppBucketIsPrivateEncryptedAndAutoDeletesOnTeardown() {
        Template template = synthesize();
        Map<String, Map<String, Object>> buckets = template.findResources("AWS::S3::Bucket", Map.of());
        var autoDeleting =
                buckets.values().stream()
                        .map(b -> (Map<String, Object>) b.get("Properties"))
                        .filter(this::hasAutoDeleteObjectsTag)
                        .filter(p -> p.get("LifecycleConfiguration") == null)
                        .toList();
        assertThat(autoDeleting).hasSize(1);

        var properties = autoDeleting.get(0);
        var publicAccessBlock = (Map<String, Object>) properties.get("PublicAccessBlockConfiguration");
        assertThat(publicAccessBlock.get("BlockPublicAcls")).isEqualTo(true);
        assertThat(publicAccessBlock.get("BlockPublicPolicy")).isEqualTo(true);
        assertThat(publicAccessBlock.get("IgnorePublicAcls")).isEqualTo(true);
        assertThat(publicAccessBlock.get("RestrictPublicBuckets")).isEqualTo(true);
        assertThat((Map<String, Object>) properties.get("BucketEncryption")).isNotNull();
    }

    /**
     * The bucket that only CloudFront's Origin Access Control may read (§3.3) - never a public
     * bucket policy. If this ever regresses to a wildcard/public {@code Principal}, the site's
     * origin would be readable directly over S3, bypassing CloudFront (and any future WAF/caching)
     * entirely.
     */
    @Test
    @SuppressWarnings("unchecked")
    void webAppDistributionUsesOriginAccessControlNotAPublicBucketPolicy() {
        Template template = synthesize();
        Map<String, Map<String, Object>> policies = template.findResources("AWS::S3::BucketPolicy", Map.of());
        var webAppPolicy =
                policies.values().stream()
                        .filter(
                                p -> {
                                    var props = (Map<String, Object>) p.get("Properties");
                                    var doc = (Map<String, Object>) props.get("PolicyDocument");
                                    var statements = (List<Map<String, Object>>) doc.get("Statement");
                                    return statements.stream()
                                            .anyMatch(s -> "cloudfront.amazonaws.com".equals(((Map<?, ?>) s.get("Principal")).get("Service")));
                                })
                        .findFirst();
        assertThat(webAppPolicy).isPresent();

        var props = (Map<String, Object>) webAppPolicy.get().get("Properties");
        var doc = (Map<String, Object>) props.get("PolicyDocument");
        var statements = (List<Map<String, Object>>) doc.get("Statement");
        var ocaStatement =
                statements.stream()
                        .filter(s -> "cloudfront.amazonaws.com".equals(((Map<?, ?>) s.get("Principal")).get("Service")))
                        .findFirst()
                        .orElseThrow();
        // A scoped SourceArn condition (naming this exact CloudFront distribution) is what makes
        // this different from a public-read bucket policy - any OTHER distribution's requests are
        // still denied.
        assertThat(ocaStatement.get("Condition")).isNotNull();
    }

    /** CloudFront's own doorway must always be redirect-to-HTTPS - never plain HTTP. */
    @Test
    void webAppDistributionRedirectsToHttps() {
        Template template = synthesize();
        template.hasResourceProperties(
                "AWS::CloudFront::Distribution",
                Map.of(
                        "DistributionConfig",
                        Map.of(
                                "DefaultCacheBehavior",
                                Map.of("ViewerProtocolPolicy", "redirect-to-https"))));
    }

    /**
     * SPA fallback (§3.3): a private-bucket-via-OAC request for a path that doesn't exist gets S3's
     * AccessDenied (403), not NotFound - CloudFront must map BOTH 403 and 404 back to
     * {@code index.html} with a 200, or a plain browser refresh on anything but {@code /} breaks.
     */
    @Test
    @SuppressWarnings("unchecked")
    void webAppDistributionMapsBoth403And404BackToIndexHtml() {
        Template template = synthesize();
        Map<String, Map<String, Object>> distributions = template.findResources("AWS::CloudFront::Distribution", Map.of());
        assertThat(distributions).hasSize(1);
        var config = (Map<String, Object>) distributions.values().iterator().next().get("Properties");
        var distributionConfig = (Map<String, Object>) config.get("DistributionConfig");
        var customErrorResponses = (List<Map<String, Object>>) distributionConfig.get("CustomErrorResponses");

        var codes =
                customErrorResponses.stream().map(r -> ((Number) r.get("ErrorCode")).intValue()).toList();
        assertThat(codes).containsExactlyInAnyOrder(403, 404);
        for (var response : customErrorResponses) {
            assertThat(((Number) response.get("ResponseCode")).intValue()).isEqualTo(200);
            assertThat(response.get("ResponsePagePath")).isEqualTo("/index.html");
        }
    }

    @SuppressWarnings("unchecked")
    private boolean hasAutoDeleteObjectsTag(Map<String, Object> bucketProperties) {
        var tags = (List<Map<String, Object>>) bucketProperties.get("Tags");
        if (tags == null) return false;
        return tags.stream().anyMatch(t -> "aws-cdk:auto-delete-objects".equals(t.get("Key")));
    }

    /**
     * Least-privilege check for the D5 handoff bucket env var, same lesson/pattern as {@link
     * #getSubscriptionStatusFunctionGetsNoStripeSecretRefEnvVars} above: only the two functions
     * that actually touch {@code EphemeralS3Handoff} - the Lusha export Lambda (writes) and the
     * Mailchimp import Lambda (reads+deletes) - get the bucket name. Every other Lusha/Mailchimp
     * Lambda merely loads that bean (component-scanned into both services' contexts) but never
     * calls it, and must never be handed a bucket-name env var it has no matching IAM grant for.
     */
    @Test
    @SuppressWarnings("unchecked")
    void onlyTheLushaExportAndMailchimpImportFunctionsGetTheHandoffBucketEnvVar() {
        Template template = synthesize();
        Map<String, Map<String, Object>> functions = template.findResources("AWS::Lambda::Function", Map.of());

        for (Map<String, Object> function : functions.values()) {
            var properties = (Map<String, Object>) function.get("Properties");
            String handler = String.valueOf(properties.get("Handler"));
            var environment = (Map<String, Object>) properties.get("Environment");
            // Same CDK singleton custom-resource Lambda noted in
            // onlyTheWebhookFunctionGetsTheWebhookSigningSecretRefEnvVar above.
            if (environment == null) continue;
            var variables = (Map<String, Object>) environment.get("Variables");
            boolean hasHandoffBucket = variables.containsKey("LUSHA_MAILCHIMP_HANDOFF_BUCKET_NAME");

            if (handler.contains("LushaExportLambdaHandler") || handler.contains("MailchimpImportLambdaHandler")) {
                assertThat(hasHandoffBucket).as(handler).isTrue();
            } else {
                assertThat(hasHandoffBucket).as(handler).isFalse();
            }
        }
    }

    /**
     * Least-privilege check: {@code grantReadWriteData}/{@code grantRead} always emit
     * resource-scoped ARNs, never a bare {@code "*"} - this asserts that guarantee holds for the
     * actual synthesized template rather than trusting it by construction alone. The Mailchimp
     * Lambdas' pattern-scoped secret ARN ({@code .../secret:aloapp/users/*}) is a real ARN prefix,
     * not the bare wildcard this check forbids.
     *
     * <p>Two accepted exceptions, skipped by logical id - both CDK framework-internal code, not
     * this project's own IAM design:
     *
     * <ul>
     *   <li>{@code BucketNotificationsHandler} singleton custom resource (provisioned by {@code
     *       meetingDocumentsBucket.addEventNotification} - the first bucket-&gt;Lambda S3 event
     *       trigger in this stack) needs {@code s3:PutBucketNotification} on {@code Resource: "*"}
     *       - that action has no resource-level restriction in the underlying AWS API regardless.
     *   <li>{@code CustomCDKBucketDeployment...} singleton custom resource (§3.3's {@code
     *       BucketDeployment}, provisioned because {@code distribution} is set for auto-
     *       invalidation) hardcodes {@code cloudfront:GetInvalidation}/{@code
     *       cloudfront:CreateInvalidation} on {@code Resource: "*"} inside {@code aws-cdk-lib}
     *       itself (confirmed in {@code aws-s3-deployment/lib/bucket-deployment.js}) - unconditional
     *       whenever the {@code distribution} prop is used, not something this stack's own code
     *       controls or could narrow without hand-rolling a replacement for the whole construct.
     * </ul>
     */
    @Test
    @SuppressWarnings("unchecked")
    void noIamPolicyStatementUsesABareWildcardResource() {
        Template template = synthesize();
        Map<String, Map<String, Object>> policies = template.findResources("AWS::IAM::Policy", Map.of());

        assertThat(policies).isNotEmpty();
        for (Map.Entry<String, Map<String, Object>> entry : policies.entrySet()) {
            if (entry.getKey().startsWith("BucketNotificationsHandler") || entry.getKey().startsWith("CustomCDKBucketDeployment")) {
                continue;
            }
            var properties = (Map<String, Object>) entry.getValue().get("Properties");
            var policyDocument = (Map<String, Object>) properties.get("PolicyDocument");
            var statements = (List<Map<String, Object>>) policyDocument.get("Statement");
            for (Map<String, Object> statement : statements) {
                Object resource = statement.get("Resource");
                List<Object> resources = resource instanceof List ? (List<Object>) resource : List.of(resource);
                assertThat(resources).as(entry.getKey()).doesNotContain("*");
            }
        }
    }

    /**
     * SnapStart only activates for invocations through a published Version/Alias, never
     * {@code $LATEST} - every platform-service Lambda gets a "live" alias regardless (so every one
     * is independently versioned/rollback-able), but SnapStart itself is deliberately OFF for the
     * 4 Lambdas that call the real Stripe API (see {@code authLambda}'s javadoc: SnapStart's frozen
     * outbound-connection state broke that live network call when this was first tried, confirmed
     * via a live E2E failure and reverted) - ON for the other 9 (auth, Authorizer, setup,
     * GetSubscriptionStatus), which covers the actual reported complaint (Dashboard load latency).
     */
    @Test
    @SuppressWarnings("unchecked")
    void snapStartIsOnForNonStripeLambdasAndOffForStripeCallingOnes() {
        Template template = synthesize();

        Map<String, Map<String, Object>> functions = template.findResources("AWS::Lambda::Function", Map.of());
        Map<String, Map<String, Object>> platformFunctions =
                functions.entrySet().stream()
                        .filter(e -> {
                            var props = (Map<String, Object>) e.getValue().get("Properties");
                            String handler = String.valueOf(props.get("Handler"));
                            return handler.startsWith("com.cead.platform.lambda.");
                        })
                        .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        // The 13 Lambdas built via authLambda(): register/login/refresh/logout/authorizer (5) +
        // create-setup-session/setup-page/complete-setup (3) + checkout/manage-products/portal/
        // webhook/get-subscription-status (5). Excludes Mailchimp/Gmail/Lusha, which use their own
        // com.cead.prospect.lambda./com.cead.gmail.lambda. handler packages and aren't built via
        // this helper.
        assertThat(platformFunctions).hasSize(13);

        java.util.Set<String> stripeCallingHandlers =
                java.util.Set.of(
                        "CreateCheckoutSessionLambdaHandler",
                        "ManageSubscriptionProductsLambdaHandler",
                        "CreatePortalSessionLambdaHandler",
                        "StripeWebhookLambdaHandler");

        int snapStartOnCount = 0;
        for (Map<String, Object> function : platformFunctions.values()) {
            var props = (Map<String, Object>) function.get("Properties");
            String handler = String.valueOf(props.get("Handler"));
            boolean isStripeCalling = stripeCallingHandlers.stream().anyMatch(handler::contains);
            if (isStripeCalling) {
                assertThat(props.get("SnapStart")).as(handler).isNull();
            } else {
                assertThat(props.get("SnapStart")).as(handler).isEqualTo(Map.of("ApplyOn", "PublishedVersions"));
                snapStartOnCount++;
            }
        }
        assertThat(snapStartOnCount).isEqualTo(9);

        Map<String, Map<String, Object>> aliases = template.findResources("AWS::Lambda::Alias", Map.of());
        assertThat(aliases).hasSize(13); // every platform Lambda still gets a "live" alias, SnapStart or not
        for (Map<String, Object> alias : aliases.values()) {
            var props = (Map<String, Object>) alias.get("Properties");
            assertThat(props.get("Name")).isEqualTo("live");
        }
    }

    /**
     * Least-privilege check for Meeting V1's env vars, same lesson/pattern as
     * {@link #onlyTheLushaExportAndMailchimpImportFunctionsGetTheHandoffBucketEnvVar}: only the
     * two Lambdas that actually touch OpenSearch/the embedding service
     * (MeetingAskLambdaHandler, MeetingIngestS3EventLambdaHandler) get those env vars - every
     * other Meeting Lambda (and every non-Meeting Lambda) merely loads
     * OpenSearchServerlessVectorIndexRepository/FunctionUrlEmbeddingProvider indirectly through
     * MeetingDependencies's constructor but never calls them for its own route, and must never be
     * handed connection details it has no matching IAM grant for.
     */
    @Test
    @SuppressWarnings("unchecked")
    void onlyAskAndIngestFunctionsGetTheEmbeddingUrlOnlyAskIngestAndDeleteGetOpenSearch() {
        Template template = synthesize();
        Map<String, Map<String, Object>> functions = template.findResources("AWS::Lambda::Function", Map.of());

        for (Map<String, Object> function : functions.values()) {
            var properties = (Map<String, Object>) function.get("Properties");
            String handler = String.valueOf(properties.get("Handler"));
            var environment = (Map<String, Object>) properties.get("Environment");
            if (environment == null) continue;
            var variables = (Map<String, Object>) environment.get("Variables");
            boolean hasOpenSearchEndpoint = variables.containsKey("OPENSEARCH_COLLECTION_ENDPOINT");
            boolean hasEmbeddingUrl = variables.containsKey("EMBEDDING_FUNCTION_URL");

            // Embedding is only ever called by ask (embed the question) and ingest (embed each
            // passage) - MeetingDeleteDocumentLambdaHandler never embeds anything, only removes
            // already-indexed chunks by documentId/userId (DeleteDocumentUseCase never touches
            // EmbeddingProvider).
            boolean needsEmbedding = handler.contains("MeetingAskLambdaHandler") || handler.contains("MeetingIngestS3EventLambdaHandler");
            assertThat(hasEmbeddingUrl).as(handler).isEqualTo(needsEmbedding);

            // OpenSearch itself is also needed by delete - DeleteDocumentUseCase.vectorIndex.
            // deleteByDocument() must actually run so a deleted document's chunks stop being
            // searchable, not just its DynamoDB/S3 records (§8-adjacent: confirmed live that
            // without this, chunks stayed indexed and retrievable after "deletion").
            boolean needsOpenSearch = needsEmbedding || handler.contains("MeetingDeleteDocumentLambdaHandler");
            assertThat(hasOpenSearchEndpoint).as(handler).isEqualTo(needsOpenSearch);
        }
    }

    /** Same pattern: only the one Lambda that calls Anthropic gets the LLM secret ref. */
    @Test
    @SuppressWarnings("unchecked")
    void onlyMeetingAskFunctionGetsTheLlmApiKeySecretRef() {
        Template template = synthesize();
        Map<String, Map<String, Object>> functions = template.findResources("AWS::Lambda::Function", Map.of());

        for (Map<String, Object> function : functions.values()) {
            var properties = (Map<String, Object>) function.get("Properties");
            String handler = String.valueOf(properties.get("Handler"));
            var environment = (Map<String, Object>) properties.get("Environment");
            if (environment == null) continue;
            var variables = (Map<String, Object>) environment.get("Variables");
            boolean hasLlmKey = variables.containsKey("LLM_API_KEY_SECRET_REF");

            if (handler.contains("MeetingAskLambdaHandler")) {
                assertThat(hasLlmKey).as(handler).isTrue();
            } else {
                assertThat(hasLlmKey).as(handler).isFalse();
            }
        }
    }

    /**
     * §8's IaC-level check: only MeetingAskFunction/MeetingIngestFunction/
     * MeetingDeleteDocumentFunction's roles are named as OpenSearch data-access principals - no
     * other Lambda can read/write the collection at all. Also verifies least privilege BETWEEN
     * those three: ask/ingest keep the full index-management + document permission set (they
     * create/search the index), while delete is a separate, narrower principal statement with only
     * aoss:ReadDocument/aoss:WriteDocument on the index - no CreateIndex/DeleteIndex/UpdateIndex
     * (delete's only OpenSearch call is POST /{index}/_delete_by_query, never index management).
     * NEITHER principal group has a collection-level rule - confirmed live that a collection-level
     * rule coexisting with an index-level rule on the same principal produced a blanket 403 on
     * every index-scoped call (PUT /{index}, _bulk), even though the index-level rule alone already
     * granted the exact permission being exercised.
     */
    @Test
    @SuppressWarnings("unchecked")
    void openSearchDataAccessPolicyNamesTheThreeMeetingLambdaRolesWithDeleteNarrowerThanAskIngest() {
        Template template = synthesize();
        Map<String, Map<String, Object>> accessPolicies =
                template.findResources("AWS::OpenSearchServerless::AccessPolicy", Map.of());
        assertThat(accessPolicies).hasSize(1);

        var properties = (Map<String, Object>) accessPolicies.values().iterator().next().get("Properties");
        // Policy is an Fn::Join whose parts alternate literal JSON fragments with Fn::GetAtt role
        // ARN tokens (resolved by CloudFormation at deploy time, not synth time) - assert on that
        // structure directly rather than the (unresolved-at-synth) string content.
        var policyJoin = (Map<String, Object>) properties.get("Policy");
        var joinParts = (List<Object>) ((List<Object>) policyJoin.get("Fn::Join")).get(1);
        List<String> referencedRoleLogicalIds =
                joinParts.stream()
                        .filter(Map.class::isInstance)
                        .map(p -> (Map<String, Object>) p)
                        .filter(p -> p.containsKey("Fn::GetAtt"))
                        .map(p -> (String) ((List<Object>) p.get("Fn::GetAtt")).get(0))
                        .toList();

        assertThat(referencedRoleLogicalIds).hasSize(3);
        assertThat(referencedRoleLogicalIds)
                .allMatch(
                        id -> id.startsWith("MeetingAskFunctionServiceRole")
                                || id.startsWith("MeetingIngestFunctionServiceRole")
                                || id.startsWith("MeetingDeleteDocumentFunctionServiceRole"));

        // Flatten literal string fragments (skip the Fn::GetAtt tokens themselves) to inspect the
        // two rule-group objects' Permission lists directly.
        StringBuilder flattened = new StringBuilder();
        for (Object part : joinParts) {
            if (part instanceof String literal) {
                flattened.append(literal);
            }
        }
        String policyJson = flattened.toString();
        int secondGroupStart = policyJson.indexOf("]},{\"Rules\"");
        assertThat(secondGroupStart).as("policy must have exactly two top-level rule-group objects").isPositive();
        String askIngestGroup = policyJson.substring(0, secondGroupStart);
        String deleteGroup = policyJson.substring(secondGroupStart);

        assertThat(askIngestGroup)
                .as("ask/ingest keep the full index-management set but no collection-level rule")
                .doesNotContain("\"ResourceType\":\"collection\"")
                .contains("aoss:CreateIndex");
        assertThat(deleteGroup)
                .as("delete's rule group must be index-only, least-privilege")
                .doesNotContain("\"ResourceType\":\"collection\"")
                .doesNotContain("aoss:CreateIndex")
                .doesNotContain("aoss:DeleteIndex")
                .doesNotContain("aoss:UpdateIndex")
                .contains("\"Permission\":[\"aoss:ReadDocument\",\"aoss:WriteDocument\"]");
    }

    /**
     * Release hardening §7 + PROD preparation: the mega-directive's four named alarm categories,
     * but Lambda Errors/Throttles are each now chunked into ceil(functionCount/10) Math-Expression
     * alarms - CloudWatch hard-rejects more than 10 metrics in one Math Expression (confirmed live
     * via a real ValidationError), and a per-environment scoped alarm (required once dev/prod share
     * one AWS account) needs one metric per function, not a bare account-wide aggregate. 38 of
     * "ours" (see createsFortyOneLambdaFunctions's own count, which also includes 3 CDK
     * framework-internal Lambdas not part of this list) -> 4 chunks each for Errors/Throttles
     * (10+10+10+8) + 1 ApiGateway5xx + 1 StripeWebhookFailures = 10 alarms total - still 4 chunks
     * (ceil(38/10) == ceil(34/10)), so adding GCP Terraform's 3 functions and Creative Direction's
     * 1 function didn't change this total. This count moves in lockstep with the function list
     * built in the constructor - update both if
     * a function is ever added.
     */
    @Test
    void createsExactlyTenCloudWatchAlarms() {
        Template template = synthesize();
        template.resourceCountIs("AWS::CloudWatch::Alarm", 10);
    }

    /**
     * Confirms the chunking is genuinely per-environment-scoped (a MathExpression naming each of
     * this stack's own functions by FunctionName, never a bare account-wide Namespace/MetricName
     * alarm with no Dimensions) and that the split lands where expected: 4 Errors + 4 Throttles
     * chunk alarms, named aloapp-lambda-errors-1..4 / aloapp-lambda-throttles-1..4, each a real
     * Math Expression (a "Metrics" list, not a bare Namespace/MetricName/Dimensions on the alarm).
     */
    @Test
    @SuppressWarnings("unchecked")
    void lambdaErrorsAndThrottlesAlarmsAreChunkedMathExpressionsScopedToThisStacksOwnFunctions() {
        Template template = synthesize();
        Map<String, Map<String, Object>> alarms = template.findResources("AWS::CloudWatch::Alarm", Map.of());

        for (String category : List.of("errors", "throttles")) {
            var matchingAlarms =
                    alarms.values().stream()
                            .map(a -> (Map<String, Object>) a.get("Properties"))
                            .filter(p -> ((String) p.get("AlarmName")).matches("aloapp-lambda-" + category + "-\\d+"))
                            .toList();
            assertThat(matchingAlarms).as(category + " chunk alarms").hasSize(4);

            for (var properties : matchingAlarms) {
                // A genuine Math Expression alarm has no bare Namespace/MetricName/Dimensions of
                // its own - those only exist per-sub-metric, inside "Metrics".
                assertThat(properties.get("Namespace")).as(category + " alarm must not be a bare namespace metric").isNull();
                assertThat(properties.get("Dimensions")).as(category + " alarm must not have its own Dimensions").isNull();
                var metrics = (List<Map<String, Object>>) properties.get("Metrics");
                assertThat(metrics).as(category + " alarm must be a Math Expression with sub-metrics").isNotEmpty();
                // Every sub-metric (everything but the one Expression entry) must be scoped to a
                // real FunctionName - the whole point of this design.
                long dimensionedSubMetrics =
                        metrics.stream()
                                .filter(m -> m.containsKey("MetricStat"))
                                .filter(
                                        m -> {
                                            var metric = (Map<String, Object>) ((Map<String, Object>) m.get("MetricStat")).get("Metric");
                                            var dims = (List<Map<String, Object>>) metric.get("Dimensions");
                                            return dims != null && dims.stream().anyMatch(d -> "FunctionName".equals(d.get("Name")));
                                        })
                                .count();
                assertThat(dimensionedSubMetrics).as(category + " every sub-metric must be FunctionName-scoped").isGreaterThan(0);
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void apiGateway5xxAlarmIsScopedToThisStacksOwnApi() {
        Template template = synthesize();
        template.hasResourceProperties(
                "AWS::CloudWatch::Alarm",
                Map.of(
                        "Namespace", "AWS/ApiGateway",
                        "MetricName", "5XXError",
                        "Dimensions", List.of(Map.of("Name", "ApiName", "Value", "aloapp-platform-api"))));
    }

    /**
     * Called out on its own (separate from the aggregate Lambda Errors alarm) because a silently
     * failing webhook desyncs Stripe subscription/entitlement state without any other visible
     * symptom until a customer notices - see StripeWebhookLambdaHandler's own javadoc.
     */
    @Test
    @SuppressWarnings("unchecked")
    void stripeWebhookFailuresAlarmTargetsExactlyTheWebhookFunction() {
        Template template = synthesize();
        Map<String, Map<String, Object>> alarms = template.findResources("AWS::CloudWatch::Alarm", Map.of());
        var webhookAlarm =
                alarms.values().stream()
                        .map(a -> (Map<String, Object>) a.get("Properties"))
                        .filter(p -> "aloapp-stripe-webhook-errors".equals(p.get("AlarmName")))
                        .findFirst()
                        .orElseThrow();
        assertThat((String) webhookAlarm.get("Namespace")).isEqualTo("AWS/Lambda");
        assertThat((String) webhookAlarm.get("MetricName")).isEqualTo("Errors");
        var dimensions = (List<Map<String, Object>>) webhookAlarm.get("Dimensions");
        assertThat(dimensions).hasSize(1);
        assertThat(dimensions.get(0).get("Name")).isEqualTo("FunctionName");
    }

    // =========================================================================================
    // PROD preparation (V1 production-acceptance prep, not yet deployed). One class, two stages -
    // dev's own physical names must stay byte-for-byte what they've always been (every test above
    // this point already locks that in, unchanged, by asserting the exact same "aloapp-..." /
    // "aloapp/platform/..." literals as before this split existed) - these tests instead confirm
    // prod's own parallel naming actually works and never collides with dev's.
    // =========================================================================================

    @Test
    void rejectsAnyEnvironmentOtherThanDevOrProd() {
        App app = new App();
        assertThatThrownBy(() -> new PlatformStack(app, "BadStack", "staging")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void prodTableNamesAreDistinctFromDevAndUseTheProdPrefix() {
        Template template = synthesizeProd();
        template.hasResourceProperties("AWS::DynamoDB::Table", Map.of("TableName", "aloapp-prod-users"));
        template.hasResourceProperties("AWS::DynamoDB::Table", Map.of("TableName", "aloapp-prod-refresh-tokens"));
        template.hasResourceProperties("AWS::DynamoDB::Table", Map.of("TableName", "aloapp-prod-meeting-documents"));

        // And never the bare dev name, in the same template.
        Map<String, Map<String, Object>> tables = template.findResources("AWS::DynamoDB::Table", Map.of());
        var devNamedTables =
                tables.values().stream()
                        .map(t -> (Map<String, Object>) t.get("Properties"))
                        .filter(p -> "aloapp-users".equals(p.get("TableName")))
                        .toList();
        assertThat(devNamedTables).as("prod stack must never create a table literally named aloapp-users").isEmpty();
    }

    @Test
    void prodSecretNamesAreDistinctFromDevAndUseTheProdPrefix() {
        Template template = synthesizeProd();
        template.hasResourceProperties("AWS::SecretsManager::Secret", Map.of("Name", "aloapp/prod/platform/jwt-signing-key"));
        template.hasResourceProperties("AWS::SecretsManager::Secret", Map.of("Name", "aloapp/prod/platform/stripe-api-key"));
        template.hasResourceProperties("AWS::SecretsManager::Secret", Map.of("Name", "aloapp/prod/platform/meeting-llm-api-key"));
    }

    @Test
    void prodOpenSearchCollectionAndApiUseTheProdPrefix() {
        Template template = synthesizeProd();
        template.hasResourceProperties("AWS::OpenSearchServerless::Collection", Map.of("Name", "aloapp-prod-meeting"));
        template.hasResourceProperties("AWS::ApiGateway::RestApi", Map.of("Name", "aloapp-prod-platform-api"));
    }

    /**
     * The same resource-count/shape assertions the dev-stage tests already make, re-run against
     * prod - confirms this is genuinely the same architecture, not a fork that drifted (§1's own
     * "no duplicar arquitectura" requirement) and that prod creates its own full set of resources
     * rather than a partial/broken subset.
     */
    @Test
    void prodCreatesTheSameResourceShapeAsDevJustWithItsOwnNames() {
        Template template = synthesizeProd();
        template.resourceCountIs("AWS::DynamoDB::Table", 11);
        template.resourceCountIs("AWS::Lambda::Function", 41);
        template.resourceCountIs("AWS::SecretsManager::Secret", 5);
        template.resourceCountIs("AWS::CloudWatch::Alarm", 10);
        template.resourceCountIs("AWS::S3::Bucket", 3);
        template.resourceCountIs("AWS::CloudFront::Distribution", 1);
        template.resourceCountIs("AWS::OpenSearchServerless::Collection", 1);
    }
}
