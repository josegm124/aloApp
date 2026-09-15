package com.cead.prospect.lambda;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.prospect.MailchimpServiceApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Bootstraps the existing {@link MailchimpServiceApplication}'s full bean graph once per Lambda
 * cold start - {@code WebApplicationType.NONE} means no embedded server starts (this is "not full
 * Spring Boot" in the deployment sense the rest of this plan uses that phrase), but every existing
 * Mailchimp bean (MailchimpHttpClient, ExportMailchimpCampaignsUseCase, ImportContactsFromFileUseCase,
 * ...) is reused completely unchanged. {@link PlatformBeansConfig} pulls in exactly the
 * common-platform pieces this Lambda needs (entitlement/usage/integration/secret adapters) - and
 * nothing from F001/F002's auth stack, which this Lambda never uses and which would fail to
 * construct here (no {@code app.platform.auth.jwt-signing-key} is or should be configured for a
 * product Lambda - the Authorizer owns that concern, not this one). The {@code saas} profile
 * activates {@link com.cead.prospect.saas.SaasMailchimpSecretProvider} over the Keychain provider
 * and disables the daily export scheduler, neither of which has meaning inside a Lambda's
 * ephemeral, per-invocation execution model.
 */
final class MailchimpLambdaContext {

    /**
     * {@code @Profile("saas")} is not just documentation here - without it, this class would still
     * be discovered by {@code MailchimpServiceApplication}'s own default component scan (it lives
     * under {@code com.cead.prospect.lambda}, a sub-package), and would activate in the regular
     * local/HTTP context too. The profile guard keeps it inert everywhere except this bootstrap,
     * which explicitly activates "saas".
     *
     * <p>Scanning is deliberately scoped to exact packages, not all of {@code com.cead.platform}:
     * {@code com.cead.platform.config} also holds {@code PlatformAuthProperties}, which requires a
     * JWT signing key this Lambda has no reason to have configured - {@code @EnableConfigurationProperties}
     * with an explicit class list is what keeps that one out while still picking up
     * {@code PlatformAwsProperties}/{@code PlatformCatalogAwsProperties}.
     */
    @Configuration
    @Profile("saas")
    @ComponentScan({
        "com.cead.platform.infrastructure.aws",
        "com.cead.platform.infrastructure.billing",
        "com.cead.platform.infrastructure.env",
        "com.cead.platform.infrastructure.handoff",
        "com.cead.platform.infrastructure.usage",
        "com.cead.platform.application.entitlement",
        "com.cead.platform.application.usage",
        "com.cead.platform.config"
    })
    @EnableConfigurationProperties({PlatformAwsProperties.class, PlatformCatalogAwsProperties.class})
    static class PlatformBeansConfig {}

    private static volatile ConfigurableApplicationContext context;

    private MailchimpLambdaContext() {}

    static synchronized ConfigurableApplicationContext get() {
        if (context == null) {
            context =
                    new SpringApplicationBuilder(MailchimpServiceApplication.class, PlatformBeansConfig.class)
                            .web(WebApplicationType.NONE)
                            // "lambda" activates logback-spring.xml's console-only appenders - see
                            // that file's comment. Previously this redirected app.logging.directory
                            // to /tmp instead, which avoided the crash but still wrote log files
                            // inside the Lambda; CloudWatch already captures stdout, so console-only
                            // is now used and that property is gone - no file, not even in /tmp.
                            .profiles("saas", "lambda")
                            .properties(
                                    // Exported .xlsx files still need a real writable path - /tmp is
                                    // Lambda's only one. See F003 §11 (the filesystem rule) for why
                                    // this is not a cross-product handoff path. Unrelated to logging.
                                    "app.export.base-directory=/tmp/prospect-automation",
                                    // The daily scheduler is meaningless inside a Lambda's frozen/thawed
                                    // execution model - never let it register here.
                                    "app.scheduler.mailchimp.enabled=false")
                            .run();
        }
        return context;
    }

    static <T> T bean(Class<T> type) {
        return get().getBean(type);
    }

    /**
     * For the one type with more than one bean in this context - {@link java.time.Clock},
     * common-core's JVM-default-zone {@code clock} (used for local export file naming, still
     * reachable here since this Lambda reuses every existing Mailchimp bean unchanged) alongside
     * common-platform's UTC {@code platformClock} - an unqualified {@link #bean(Class)} throws
     * {@code NoUniqueBeanDefinitionException}. Callers that need {@code Clock} must go through
     * here and name the bean explicitly.
     */
    static <T> T bean(String name, Class<T> type) {
        return get().getBean(name, type);
    }
}
