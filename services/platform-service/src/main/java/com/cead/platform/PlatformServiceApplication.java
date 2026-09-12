package com.cead.platform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of the SaaS auth foundation (F001).
 *
 * <p>As of F001 there is no production {@code UserRepository}/{@code RefreshTokenRepository} bean
 * available - both are {@code InMemory*} test doubles living in common-platform's test sources,
 * deliberately never on this application's runtime classpath. Wiring the real DynamoDB
 * implementations is F002 scope, so this application does not start end-to-end yet; its own test
 * suite exercises the HTTP layer with mocked use cases instead.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PlatformServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PlatformServiceApplication.class, args);
    }
}
