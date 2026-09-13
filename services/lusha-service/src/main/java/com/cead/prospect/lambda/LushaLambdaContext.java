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
        "com.cead.platform.infrastructure.env",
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
                            .profiles("saas")
                            .run();
        }
        return context;
    }

    static <T> T bean(Class<T> type) {
        return get().getBean(type);
    }
}
