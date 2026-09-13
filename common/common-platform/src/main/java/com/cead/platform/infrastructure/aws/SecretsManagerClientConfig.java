package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformAwsProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;

@Configuration
public class SecretsManagerClientConfig {

    @Bean
    public SecretsManagerClient secretsManagerClient(PlatformAwsProperties properties) {
        return SecretsManagerClient.builder().region(Region.of(properties.region())).build();
    }
}
