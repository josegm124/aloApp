package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Regression guard for the Lambda cold-start logging crash found in this project's first real
 * deployment (in lusha-service; mailchimp-service's own {@code MailchimpLambdaContext} previously
 * avoided it by redirecting LOG_DIR to /tmp, which the user asked to replace with true console-only
 * logging instead). With LOG_DIR left at its default ({@code ${user.home}/Downloads/
 * prospect-automation/logs}), Spring Boot's logback-spring.xml file appenders fail to open on AWS
 * Lambda's read-only filesystem, and Spring Boot treats that as fatal - the whole Lambda cold start
 * aborts with an opaque 502, before any application code ever runs.
 *
 * <p>Boots a bare Spring Boot app (not {@link MailchimpLambdaContext#get()}, which memoizes its
 * context in a static field and would only reconfigure logging once per JVM) with the same {@code
 * "saas", "lambda"} profiles {@code MailchimpLambdaContext} activates, pointed at a temp directory
 * standing in for a read-only home. This is the actual {@code logback-spring.xml} on this module's
 * classpath - not a reimplementation - so a regression (profile removed, appender un-wrapped) fails
 * this test.
 */
class LambdaLoggingProfileTest {

    @SpringBootApplication
    static class MinimalApp {}

    @Test
    void lambdaProfileStartsCleanlyAndNeverCreatesLogFilesUnderHome(@TempDir Path fakeReadOnlyHome) {
        String previousUserHome = System.getProperty("user.home");
        System.setProperty("user.home", fakeReadOnlyHome.toString());
        ConfigurableApplicationContext context = null;
        try {
            context =
                    assertDoesNotThrow(
                            () ->
                                    new SpringApplicationBuilder(MinimalApp.class)
                                            .web(WebApplicationType.NONE)
                                            .profiles("saas", "lambda")
                                            .run(),
                            "lambda-profile logging config must never fail Lambda cold start");

            Path wouldBeLogDir = fakeReadOnlyHome.resolve("Downloads").resolve("prospect-automation").resolve("logs");
            assertThat(Files.exists(wouldBeLogDir))
                    .as("the lambda profile must never attempt to create the local-mode log directory")
                    .isFalse();
        } finally {
            if (context != null) {
                context.close();
            }
            System.setProperty("user.home", previousUserHome);
        }
    }
}
