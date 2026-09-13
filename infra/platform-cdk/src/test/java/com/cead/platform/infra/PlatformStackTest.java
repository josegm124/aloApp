package com.cead.platform.infra;

import static org.assertj.core.api.Assertions.assertThat;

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

    @Test
    void synthesizesSuccessfully() {
        assertThat(synthesize()).isNotNull();
    }

    @Test
    void createsExactlySixDynamoDbTablesOnDemandBilling() {
        Template template = synthesize();
        // Users, RefreshTokens, Integrations (F002) + Entitlements, Usage, Audit (F003).
        template.resourceCountIs("AWS::DynamoDB::Table", 6);
        template.hasResourceProperties("AWS::DynamoDB::Table", Map.of("BillingMode", "PAY_PER_REQUEST"));
    }

    @Test
    void createsSevenLambdaFunctions() {
        Template template = synthesize();
        // register, login, refresh, logout, authorizer (F002) + mailchimp export, import (F003).
        template.resourceCountIs("AWS::Lambda::Function", 7);
    }

    @Test
    void allFourAuthRoutesRemainPublic() {
        Template template = synthesize();
        var noneMethods =
                template.findResources(
                        "AWS::ApiGateway::Method", Map.of("Properties", Map.of("AuthorizationType", "NONE")));
        assertThat(noneMethods).hasSize(4);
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
    void bothMailchimpMethodsReferenceTheAuthorizerAndRequireCustomAuth() {
        Template template = synthesize();
        var customAuthMethods =
                template.findResources(
                        "AWS::ApiGateway::Method",
                        Map.of(
                                "Properties",
                                Map.of("AuthorizationType", "CUSTOM", "AuthorizerId", Match.anyValue())));
        assertThat(customAuthMethods).hasSize(2);
    }

    @Test
    void createsExactlyOneSecret() {
        Template template = synthesize();
        template.resourceCountIs("AWS::SecretsManager::Secret", 1);
    }

    /**
     * Least-privilege check: {@code grantReadWriteData}/{@code grantRead} always emit
     * resource-scoped ARNs, never a bare {@code "*"} - this asserts that guarantee holds for the
     * actual synthesized template rather than trusting it by construction alone. The Mailchimp
     * Lambdas' pattern-scoped secret ARN ({@code .../secret:aloapp/users/*}) is a real ARN prefix,
     * not the bare wildcard this check forbids.
     */
    @Test
    @SuppressWarnings("unchecked")
    void noIamPolicyStatementUsesABareWildcardResource() {
        Template template = synthesize();
        Map<String, Map<String, Object>> policies = template.findResources("AWS::IAM::Policy", Map.of());

        assertThat(policies).isNotEmpty();
        for (Map<String, Object> policy : policies.values()) {
            var properties = (Map<String, Object>) policy.get("Properties");
            var policyDocument = (Map<String, Object>) properties.get("PolicyDocument");
            var statements = (List<Map<String, Object>>) policyDocument.get("Statement");
            for (Map<String, Object> statement : statements) {
                Object resource = statement.get("Resource");
                List<Object> resources = resource instanceof List ? (List<Object>) resource : List.of(resource);
                assertThat(resources).doesNotContain("*");
            }
        }
    }
}
