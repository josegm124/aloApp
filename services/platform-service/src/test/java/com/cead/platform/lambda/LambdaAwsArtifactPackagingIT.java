package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;

/**
 * Regression guard for the AWS Lambda deployment artifact's internal layout - see the
 * maven-shade-plugin/spring-boot-maven-plugin declaration-order comment in this module's pom.xml.
 * If spring-boot-maven-plugin's repackage ever ran before shade again, every Lambda handler class
 * would silently end up under BOOT-INF/classes/ instead of the jar root - invisible to AWS
 * Lambda's plain classloader, producing a runtime-only ClassNotFoundException no other test here
 * catches (found via this project's first real deployment).
 *
 * <p>Runs at {@code mvn verify} (Failsafe), after {@code package} builds the jar this inspects -
 * {@code mvn test} does not build the AWS artifact and would have nothing to check.
 */
class LambdaAwsArtifactPackagingIT {

    private static final File AWS_JAR = new File("target/platform-service-1.0.0-aws.jar");

    private static final Set<String> EXPECTED_HANDLER_CLASSES =
            Set.of(
                    "com/cead/platform/lambda/RegisterLambdaHandler.class",
                    "com/cead/platform/lambda/LoginLambdaHandler.class",
                    "com/cead/platform/lambda/RefreshLambdaHandler.class",
                    "com/cead/platform/lambda/LogoutLambdaHandler.class",
                    "com/cead/platform/lambda/JwtLambdaAuthorizerHandler.class");

    @Test
    void awsJarHasNoBootInfNestingAndHandlersAreAtTheJarRoot() throws Exception {
        assertThat(AWS_JAR).as("run `mvn package` first - this IT inspects the packaged AWS artifact").exists();

        Set<String> entries = new HashSet<>();
        try (JarFile jar = new JarFile(AWS_JAR)) {
            Enumeration<JarEntry> jarEntries = jar.entries();
            while (jarEntries.hasMoreElements()) {
                entries.add(jarEntries.nextElement().getName());
            }
        }

        assertThat(entries)
                .as("no entry may live under BOOT-INF/ - that means shade merged an already"
                        + " Spring-Boot-repackaged jar instead of the plain compiled classes")
                .noneMatch(name -> name.startsWith("BOOT-INF/"));

        assertThat(entries)
                .as("every Lambda handler class must be directly on the jar's root classpath")
                .containsAll(EXPECTED_HANDLER_CLASSES);
    }
}
