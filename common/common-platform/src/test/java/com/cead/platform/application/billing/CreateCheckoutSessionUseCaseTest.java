package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.billing.BillingProductNotSupportedException;
import com.cead.platform.domain.billing.InvalidRedirectUrlException;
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
                new StripeProductCatalog(
                "price_mailchimp", "price_lusha", "price_gmail", "price_meeting", "price_bundle", "price_gcp_terraform", "price_creative_direction");
        AllowedRedirectOrigins allowedRedirectOrigins = new AllowedRedirectOrigins(Set.of("https://app"));
        useCase = new CreateCheckoutSessionUseCase(subscriptions, stripeGateway, catalog, allowedRedirectOrigins, CLOCK);
    }

    @Test
    void checkoutIsRefusedWhenTheRedirectUrlsAreNotOnAnAllowedOrigin() {
        UserId userId = UserId.generate();

        assertThatThrownBy(() -> useCase.execute(userId, "user@example.com", "mailchimp", "https://evil.example/success", "https://app/cancel"))
                .isInstanceOf(InvalidRedirectUrlException.class);
        assertThat(stripeGateway.checkoutCalls()).isEmpty();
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
    void checkoutIsRefusedWhileAnActiveSubscriptionExists() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_existing", "sub_existing", SubscriptionStatus.ACTIVE, Set.of("MAILCHIMP"), null, CLOCK.instant()));

        assertThatThrownBy(() -> useCase.execute(userId, "user@example.com", "lusha", "https://app/success", "https://app/cancel"))
                .isInstanceOf(SubscriptionAlreadyExistsException.class);
        assertThat(stripeGateway.checkoutCalls()).isEmpty();
    }

    @Test
    void checkoutIsRefusedWhileAPastDueSubscriptionExists() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_existing", "sub_existing", SubscriptionStatus.PAST_DUE, Set.of("MAILCHIMP"), null, CLOCK.instant()));

        assertThatThrownBy(() -> useCase.execute(userId, "user@example.com", "lusha", "https://app/success", "https://app/cancel"))
                .isInstanceOf(SubscriptionAlreadyExistsException.class);
        assertThat(stripeGateway.checkoutCalls()).isEmpty();
    }

    /**
     * Real bug found during Web V1's first live use: a churned user (status CANCELED) whose
     * Subscription row still carries the old, now-dead stripeSubscriptionId was permanently
     * blocked from ever checking out again - the old refusal condition keyed on "an id was ever
     * assigned", not on whether that subscription is still actually live in Stripe.
     */
    @Test
    void aCanceledSubscriberCanCheckOutAgainAndReusesTheSameStripeCustomer() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_existing", "sub_old_canceled", SubscriptionStatus.CANCELED, Set.of(), null, CLOCK.instant()));

        CheckoutSessionInfo info = useCase.execute(userId, "user@example.com", "mailchimp", "https://app/success", "https://app/cancel");

        assertThat(info.url()).startsWith("https://checkout.stripe.com/");
        assertThat(stripeGateway.checkoutCalls()).hasSize(1);
        assertThat(stripeGateway.checkoutCalls().get(0)).startsWith("cus_existing:");
    }

    /** Same bug, second real-world trigger: a first payment that never completed (Stripe's own incomplete/incomplete_expired). */
    @Test
    void aSubscriberWhoseFirstPaymentNeverCompletedCanCheckOutAgain() {
        UserId userId = UserId.generate();
        subscriptions.save(new Subscription(userId, "cus_existing", "sub_never_paid", SubscriptionStatus.INACTIVE, Set.of(), null, CLOCK.instant()));

        CheckoutSessionInfo info = useCase.execute(userId, "user@example.com", "mailchimp", "https://app/success", "https://app/cancel");

        assertThat(info.url()).startsWith("https://checkout.stripe.com/");
        assertThat(stripeGateway.checkoutCalls()).hasSize(1);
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
