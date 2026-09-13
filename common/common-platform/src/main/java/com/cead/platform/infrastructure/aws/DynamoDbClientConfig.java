package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformAwsProperties;
import java.net.URI;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;

/**
 * Real AWS runtime wiring only. Credentials come from the default provider chain (the Lambda
 * execution role in production) - nothing here is configured explicitly. Tests build their own
 * {@link DynamoDbClient} pointed at DynamoDB Local instead of using these beans, per the confirmed
 * repository pattern (InMemory for unit tests, DynamoDB Local for repository integration tests,
 * this real client for AWS runtime).
 */
@Configuration
public class DynamoDbClientConfig {

    @Bean
    public DynamoDbClient dynamoDbClient(PlatformAwsProperties properties) {
        DynamoDbClientBuilder builder = DynamoDbClient.builder().region(Region.of(properties.region()));
        if (properties.dynamoDbEndpointOverride() != null && !properties.dynamoDbEndpointOverride().isBlank()) {
            // Local development only (DynamoDB Local) - see PlatformAwsProperties javadoc.
            builder.endpointOverride(URI.create(properties.dynamoDbEndpointOverride()));
        }
        return builder.build();
    }

    @Bean
    public DynamoDbEnhancedClient dynamoDbEnhancedClient(DynamoDbClient dynamoDbClient) {
        return DynamoDbEnhancedClient.builder().dynamoDbClient(dynamoDbClient).build();
    }
}
