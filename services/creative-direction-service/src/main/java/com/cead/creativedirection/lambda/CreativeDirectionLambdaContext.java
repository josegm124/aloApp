package com.cead.creativedirection.lambda;

import com.cead.creativedirection.CreativeDirectionServiceApplication;
import com.cead.platform.config.PlatformAwsProperties;
import com.cead.platform.config.PlatformCatalogAwsProperties;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Bootstraps {@link CreativeDirectionServiceApplication}'s full bean graph once per Lambda cold
 * start - {@code WebApplicationType.NONE}, no embedded server. Mirrors
 * {@code GcpTerraformLambdaContext}/{@code GmailLambdaContext} exactly: no local REST mode, so no
 * second "lambda" logging profile to steer away from either.
 */
final class CreativeDirectionLambdaContext {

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

    private CreativeDirectionLambdaContext() {}

    static synchronized ConfigurableApplicationContext get() {
        if (context == null) {
            context =
                    new SpringApplicationBuilder(CreativeDirectionServiceApplication.class, PlatformBeansConfig.class)
                            .web(WebApplicationType.NONE)
                            .profiles("saas")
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
