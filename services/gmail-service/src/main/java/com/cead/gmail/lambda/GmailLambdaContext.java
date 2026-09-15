package com.cead.gmail.lambda;

import com.cead.gmail.config.GmailAwsProperties;
import com.cead.gmail.service.GmailServiceApplication;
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
 * Bootstraps the full {@code com.cead.gmail} bean graph once per Lambda cold start -
 * {@code WebApplicationType.NONE}, no embedded server, mirroring F003's
 * {@code MailchimpLambdaContext}. Pulls in exactly the common-platform pieces this Lambda needs
 * (entitlement/usage/integration/secret adapters) and nothing from F001/F002's auth stack, which
 * this Lambda never uses and which would fail to construct here (no
 * {@code app.platform.auth.jwt-signing-key} is or should be configured for a product Lambda - the
 * Authorizer owns that concern).
 */
final class GmailLambdaContext {

    @Configuration
    @Profile("saas")
    @ComponentScan({
        "com.cead.platform.infrastructure.aws",
        "com.cead.platform.infrastructure.billing",
        "com.cead.platform.infrastructure.env",
        "com.cead.platform.infrastructure.usage",
        "com.cead.platform.application.entitlement",
        "com.cead.platform.application.usage",
        "com.cead.platform.config"
    })
    @EnableConfigurationProperties({PlatformAwsProperties.class, PlatformCatalogAwsProperties.class, GmailAwsProperties.class})
    static class PlatformBeansConfig {}

    private static volatile ConfigurableApplicationContext context;

    private GmailLambdaContext() {}

    static synchronized ConfigurableApplicationContext get() {
        if (context == null) {
            context =
                    new SpringApplicationBuilder(GmailServiceApplication.class, PlatformBeansConfig.class)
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
