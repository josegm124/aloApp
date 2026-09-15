package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformAwsProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Real AWS runtime wiring only, same convention as {@link DynamoDbClientConfig}. Harmless to
 * construct in any Lambda that scans this package - unlike {@code EphemeralS3Handoff}, this bean
 * needs no bucket-specific environment variable, so it never fails a cold start for a Lambda that
 * doesn't actually use it.
 */
@Configuration
public class S3ClientConfig {

    @Bean
    public S3Client s3Client(PlatformAwsProperties properties) {
        return S3Client.builder().region(Region.of(properties.region())).build();
    }
}
