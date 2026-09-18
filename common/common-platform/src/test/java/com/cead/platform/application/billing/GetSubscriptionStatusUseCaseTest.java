package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemorySubscriptionRepository;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GetSubscriptionStatusUseCaseTest {

    private final InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final GetSubscriptionStatusUseCase useCase = new GetSubscriptionStatusUseCase(subscriptions, entitlements);

    @Test
    void aUserWithNoSubscriptionYetSeesNullSubscriptionAndAllEntitlementsInactive() {
        UserId userId = UserId.generate();

        SubscriptionStatusView view = useCase.execute(userId);

        assertThat(view.subscription()).isNull();
        assertThat(view.entitlements()).containsOnlyKeys("MAILCHIMP", "LUSHA", "GMAIL", "MEETING", "GCP_TERRAFORM", "CREATIVE_DIRECTION");
        assertThat(view.entitlements().values()).allMatch(status -> status == EntitlementStatus.INACTIVE);
    }

    @Test
    void anActiveSubscriberSeesTheirRealSubscriptionAndEntitlements() {
        UserId userId = UserId.generate();
        subscriptions.save(
                new Subscription(userId, "cus_1", "sub_1", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), Instant.parse("2026-10-01T00:00:00Z"), Instant.now()));
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));

        SubscriptionStatusView view = useCase.execute(userId);

        assertThat(view.subscription().status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(view.subscription().products()).containsExactly("MAILCHIMP");
        assertThat(view.entitlements().get("MAILCHIMP")).isEqualTo(EntitlementStatus.ACTIVE);
        assertThat(view.entitlements().get("LUSHA")).isEqualTo(EntitlementStatus.INACTIVE);
    }
}
