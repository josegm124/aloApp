package com.cead.platform.infrastructure.billing;

import com.cead.platform.domain.billing.SubscriptionRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;

/**
 * {@code infrastructure.billing} deliberately has no {@code @Repository}-annotated classes of its
 * own (platform-service's Lambdas wire everything here manually via {@code PlatformDependencies},
 * never through Spring) - this one {@code @Configuration} class exists solely so the Spring-based
 * services (Mailchimp/Gmail/Lusha, which now need {@link SubscriptionRepository} for
 * {@link StripeSubscriptionUsagePeriodProvider}) can pick up a real bean, without annotating
 * {@link DynamoDbSubscriptionRepository} itself (its constructor takes a raw table-name
 * {@code String}, which Spring can't autowire without an explicit binding source anyway).
 */
@Configuration
public class SubscriptionRepositoryConfig {

    @Bean
    public SubscriptionRepository subscriptionRepository(DynamoDbEnhancedClient enhancedClient) {
        return new DynamoDbSubscriptionRepository(enhancedClient, System.getenv("SUBSCRIPTIONS_TABLE_NAME"));
    }
}
