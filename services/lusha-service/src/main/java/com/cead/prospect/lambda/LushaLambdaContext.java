package com.cead.prospect.lambda;

import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.prospect.LushaServiceApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Bootstraps the existing {@link LushaServiceApplication}'s full bean graph once per Lambda cold
 * start - {@code WebApplicationType.NONE} means no embedded server starts, but every existing Lusha
 * bean ({@code LushaHttpClient}, {@code SearchContactsUseCase}, {@code RevealContactsUseCase}, ...)
 * is reused completely unchanged. Mirrors F003's {@code MailchimpLambdaContext} exactly - see that
 * class's javadoc for why the component scan is scoped to exact packages rather than all of
 * {@code com.cead.platform} (avoiding {@code PlatformAuthProperties}'s JWT-signing-key requirement,
 * which this Lambda never needs). The {@code saas} profile activates
 * {@link com.cead.prospect.saas.SaasLushaSecretProvider} over the Keychain provider.
 */
final class LushaLambdaContext {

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

    private LushaLambdaContext() {}

    static synchronized ConfigurableApplicationContext get() {
        if (context == null) {
            context =
                    new SpringApplicationBuilder(LushaServiceApplication.class, PlatformBeansConfig.class)
                            .web(WebApplicationType.NONE)
                            // "lambda" activates logback-spring.xml's console-only appenders - see
                            // that file's comment. AWS Lambda's filesystem is read-only outside
                            // /tmp; the local-mode file appenders fail to open there and Spring
                            // Boot treats that as fatal, aborting the whole cold start.
                            .profiles("saas", "lambda")
                            .properties(
                                    // Search/reveal never touch ExportPathResolver, so this was never
                                    // needed until LushaExportLambdaHandler reused the local-mode
                                    // ExportLushaProspectsUseCase, which does - mirrors
                                    // MailchimpLambdaContext's identical override, same reason.
                                    "app.export.base-directory=/tmp/prospect-automation")
                            .run();
        }
        return context;
    }

    static <T> T bean(Class<T> type) {
        return get().getBean(type);
    }

    /**
     * For the one type with more than one bean in this context - {@link java.time.Clock}, common-
     * core's JVM-default-zone {@code clock} alongside common-platform's UTC {@code platformClock} -
     * an unqualified {@link #bean(Class)} throws {@code NoUniqueBeanDefinitionException}. Callers
     * that need {@code Clock} must go through here and name the bean explicitly.
     */
    static <T> T bean(String name, Class<T> type) {
        return get().getBean(name, type);
    }
}
