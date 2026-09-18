package com.cead.gcpterraform.lambda;

import com.cead.gcpterraform.GcpTerraformServiceApplication;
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
 * Bootstraps {@link GcpTerraformServiceApplication}'s full bean graph once per Lambda cold start -
 * {@code WebApplicationType.NONE} means no embedded server starts. Mirrors Lusha's/Gmail's
 * {@code XLambdaContext} exactly - see {@code LushaLambdaContext}'s javadoc for why the component
 * scan is scoped to exact platform packages rather than all of {@code com.cead.platform} (avoiding
 * {@code PlatformAuthProperties}'s JWT-signing-key requirement, which this Lambda never needs).
 * This product has no local REST mode at all (mirrors {@code GmailLambdaContext} exactly, not
 * Lusha's - there is no {@code logback-spring.xml}/local-file-appender split to steer away from
 * with a second "lambda" profile, since this service is never run outside Lambda).
 */
final class GcpTerraformLambdaContext {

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

    private GcpTerraformLambdaContext() {}

    static synchronized ConfigurableApplicationContext get() {
        if (context == null) {
            context =
                    new SpringApplicationBuilder(GcpTerraformServiceApplication.class, PlatformBeansConfig.class)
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
