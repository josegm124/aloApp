package com.cead.platform.infrastructure.aws;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;

/**
 * Resolves the F001 JWT signing key from AWS Secrets Manager - reusing the same secret-management
 * mechanism already approved for provider credentials (§8: not a new AWS storage choice) - rather
 * than ever committing it to source.
 *
 * <p>Activated only when {@code app.platform.aws.jwt-signing-key-secret-ref} is set: fetches that
 * secret and injects it as {@code app.platform.auth.jwt-signing-key} before
 * {@code PlatformAuthProperties} binds, so F001's token semantics/classes are untouched. Left
 * unset (the local-development default), this is a no-op and {@code application.yml}'s dev-only
 * value keeps working exactly as in F001.
 */
public class SecretsManagerJwtSigningKeyEnvironmentPostProcessor implements EnvironmentPostProcessor {

    private static final String SECRET_REF_PROPERTY = "app.platform.aws.jwt-signing-key-secret-ref";
    private static final String TARGET_PROPERTY = "app.platform.auth.jwt-signing-key";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String secretRef = environment.getProperty(SECRET_REF_PROPERTY);
        if (secretRef == null || secretRef.isBlank()) {
            return;
        }
        String region = environment.getProperty("app.platform.aws.region", "us-east-1");
        try (SecretsManagerClient client = SecretsManagerClient.builder().region(Region.of(region)).build()) {
            String signingKey =
                    client.getSecretValue(GetSecretValueRequest.builder().secretId(secretRef).build())
                            .secretString();
            environment
                    .getPropertySources()
                    .addFirst(new MapPropertySource("platformJwtSigningKey", Map.of(TARGET_PROPERTY, signingKey)));
        }
    }
}
