package com.cead.gmail.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;

/**
 * Regression guard for the AWS Lambda deployment artifact's internal layout. This module has no
 * spring-boot-maven-plugin today (see this module's pom.xml comment) so it is not affected by the
 * BOOT-INF/classes nesting bug found in platform-service/mailchimp-service/lusha-service's first
 * real deployment - this IT exists so that if spring-boot-maven-plugin is ever added here later,
 * the same silent failure (every Lambda handler class invisible to AWS Lambda's plain
 * classloader) is caught immediately instead of only at deploy time.
 *
 * <p>Runs at {@code mvn verify} (Failsafe), after {@code package} builds the jar this inspects -
 * {@code mvn test} does not build the AWS artifact and would have nothing to check.
 */
class LambdaAwsArtifactPackagingIT {

    private static final File AWS_JAR = new File("target/gmail-service-1.0.0-aws.jar");

    private static final Set<String> EXPECTED_HANDLER_CLASSES =
            Set.of(
                    "com/cead/gmail/lambda/ListConnectedAccountsLambdaHandler.class",
                    "com/cead/gmail/lambda/ListEmailsLambdaHandler.class",
                    "com/cead/gmail/lambda/GetEmailLambdaHandler.class",
                    "com/cead/gmail/lambda/SearchEmailsLambdaHandler.class",
                    "com/cead/gmail/lambda/ConnectGmailAccountLambdaHandler.class",
                    "com/cead/gmail/lambda/DisconnectGmailAccountLambdaHandler.class",
                    "com/cead/gmail/lambda/GmailOAuthCallbackLambdaHandler.class");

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
