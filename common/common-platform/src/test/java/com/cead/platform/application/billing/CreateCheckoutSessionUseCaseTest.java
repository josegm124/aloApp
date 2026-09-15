package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.billing.BillingProductNotSupportedException;
import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionAlreadyExistsException;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FakeStripeGateway;
import com.cead.platform.support.InMemorySubscriptionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CreateCheckoutSessionUseCaseTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);

    private InMemorySubscriptionRepository subscriptions;
    private FakeStripeGateway stripeGateway;
    private CreateCheckoutSessionUseCase useCase;

    @BeforeEach
    void setUp() {
        subscriptions = new InMemorySubscriptionRepository();
        stripeGateway = new FakeStripeGateway();
        StripeProductCatalog catalog =
                new StripeProductCatalog("price_mailchimp", "price_lusha", "price_gmail", "price_meeting", "price_bundle");
        useCase = new CreateCheckoutSessionUseCase(subscriptions, stripeGateway, catalog, CLOCK);
    }

    @Test
    void firstCheckoutCreatesACustomerAndAWorkingCheckoutUrl() {
        UserId userId = UserId.generate();

        CheckoutSessionInfo info = useCase.execute(userId, "user@example.com", "mailchimp", "https://app/success", "https://app/cancel");

        assertThat(info.url()).startsWith("https://checkout.stripe.com/");
        assertThat(stripeGateway.checkoutCalls()).hasSize(1);
        assertThat(stripeGateway.checkoutCalls().get(0)).endsWith(":price_mailchimp");
        // Real bug found during Block C live E2E bootstrap: the Checkout Session was never
        // stamped with client_reference_id, so ProcessStripeWebhookUseCase#handleCheckoutCompleted
        // (which reads session.getClientReferenceId()) would always treat every real
        // checkout.session.completed event as unresolvable. Fixed by threading userId through to
        // the gateway call - this assertion is the regression guard.
        assertThat(stripeGateway.checkoutClientReferenceIds()).containsExactly(userId.value());

        Subscription saved = subscriptions.find(userId).orElseThrow();
        assertThat(saved.stripeCustomerId()).isNotBlank();
        assertThat(saved.stripeSubscriptionId()).isNull(); // not yet confirmed - webhook will set this
        assertThat(saved.status()).isEqualTo(SubscriptionStatus.INACTIVE);
    }

    @Test
    void aRetriedCheckoutBeforeCompletionReusesTheSameStripeCustomer() {
        UserId userId = UserId.generate();

        useCase.execute(userId, "user@example.com", "mailchimp", "https://app/success", "https://app/cancel");
        String firstCustomerId = subscriptions.find(userId).orElseThrow().stripeCustomerId();

        useCase.execute(userId, "user@example.com", "lusha", "https://app/success", "https://app/cancel");
        String secondCustomerId = subscriptions.find(userId).orElseThrow().stripeCustomerId();

        assertThat(secondCustomerId).isEqualTo(firstCustomerId);
        assertThat(stripeGateway.checkoutCalls()).hasSize(2); // two Checkout Sessions, one Customer
    }

    @Test
    void checkoutIsRefusedOnceARealSubscriptionAlreadyExists() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_existing", "sub_existing", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), null, CLOCK.instant()));

        assertThatThrownBy(() -> useCase.execute(userId, "user@example.com", "lusha", "https://app/success", "https://app/cancel"))
                .isInstanceOf(SubscriptionAlreadyExistsException.class);
        assertThat(stripeGateway.checkoutCalls()).isEmpty();
    }

    @Test
    void unsupportedProductIsRejectedBeforeTouchingStripe() {
        UserId userId = UserId.generate();

        assertThatThrownBy(() -> useCase.execute(userId, "user@example.com", "not-a-real-product", "https://app/success", "https://app/cancel"))
                .isInstanceOf(BillingProductNotSupportedException.class);
        assertThat(stripeGateway.checkoutCalls()).isEmpty();
        assertThat(subscriptions.find(userId)).isEmpty();
    }
}
