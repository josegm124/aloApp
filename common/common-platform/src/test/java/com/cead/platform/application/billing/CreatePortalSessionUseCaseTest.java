package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.billing.InvalidRedirectUrlException;
import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionNotFoundException;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FakeStripeGateway;
import com.cead.platform.support.InMemorySubscriptionRepository;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CreatePortalSessionUseCaseTest {

    private static final AllowedRedirectOrigins ALLOWED_ORIGINS = new AllowedRedirectOrigins(Set.of("https://app"));

    @Test
    void returnsAPortalUrlForAnExistingCustomer() {
        InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
        FakeStripeGateway stripeGateway = new FakeStripeGateway();
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_1", "sub_1", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), null, Instant.now()));
        CreatePortalSessionUseCase useCase = new CreatePortalSessionUseCase(subscriptions, stripeGateway, ALLOWED_ORIGINS);

        String url = useCase.execute(userId, "https://app/account");

        assertThat(url).startsWith("https://billing.stripe.com/fake/portal/cus_1");
    }

    @Test
    void refusesWhenTheUserHasNoStripeCustomerAtAll() {
        InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
        CreatePortalSessionUseCase useCase = new CreatePortalSessionUseCase(subscriptions, new FakeStripeGateway(), ALLOWED_ORIGINS);

        assertThatThrownBy(() -> useCase.execute(UserId.generate(), "https://app/account"))
                .isInstanceOf(SubscriptionNotFoundException.class);
    }

    @Test
    void refusesWhenTheReturnUrlIsNotOnAnAllowedOrigin() {
        InMemorySubscriptionRepository subscriptions = new InMemorySubscriptionRepository();
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_1", "sub_1", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), null, Instant.now()));
        CreatePortalSessionUseCase useCase = new CreatePortalSessionUseCase(subscriptions, new FakeStripeGateway(), ALLOWED_ORIGINS);

        assertThatThrownBy(() -> useCase.execute(userId, "https://evil.example/account"))
                .isInstanceOf(InvalidRedirectUrlException.class);
    }
}
