package com.cead.platform.infra;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import software.amazon.awscdk.App;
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
    void createsExactlyThreeDynamoDbTablesOnDemandBilling() {
        Template template = synthesize();
        template.resourceCountIs("AWS::DynamoDB::Table", 3);
        template.hasResourceProperties(
                "AWS::DynamoDB::Table", Map.of("BillingMode", "PAY_PER_REQUEST"));
    }

    /**
     * Phase-boundary decision (documented in {@link PlatformStack}'s javadoc, not an F002 gap):
     * the Authorizer Lambda function is created and IAM-permissioned here, but the CDK
     * {@code TokenAuthorizer}/{@code AWS::ApiGateway::Authorizer} construct is NOT created yet -
     * CDK hard-fails synthesis if it's attached to zero Methods, and F002 has no protected route.
     * F003 creates and attaches it to the first Mailchimp Method.
     */
    @Test
    void authorizerFunctionExistsButIsNotYetAttachedToApiGateway() {
        Template template = synthesize();
        template.resourceCountIs("AWS::ApiGateway::Authorizer", 0);
        template.hasResourceProperties(
                "AWS::Lambda::Function", Map.of("Handler", "com.cead.platform.lambda.JwtLambdaAuthorizerHandler::handleRequest"));
    }

    @Test
    void allFourPublicAuthRoutesHaveNoAuthorization() {
        Template template = synthesize();
        var noneMethods =
                template.findResources(
                        "AWS::ApiGateway::Method", Map.of("Properties", Map.of("AuthorizationType", "NONE")));
        assertThat(noneMethods).hasSize(4);
    }

    @Test
    void createsFiveLambdaFunctions() {
        Template template = synthesize();
        // register, login, refresh, logout, and the (not-yet-attached) authorizer.
        template.resourceCountIs("AWS::Lambda::Function", 5);
    }

    @Test
    void createsExactlyOneSecret() {
        Template template = synthesize();
        template.resourceCountIs("AWS::SecretsManager::Secret", 1);
    }

    /**
     * Least-privilege check: {@code grantReadWriteData}/{@code grantRead} always emit
     * resource-scoped ARNs, never a bare {@code "*"} - this asserts that guarantee holds for the
     * actual synthesized template rather than trusting it by construction alone.
     */
    @Test
    @SuppressWarnings("unchecked")
    void noIamPolicyStatementUsesAWildcardResource() {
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
