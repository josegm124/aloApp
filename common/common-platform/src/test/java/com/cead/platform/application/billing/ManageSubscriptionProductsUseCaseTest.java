package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.billing.InvalidProductChangeException;
import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionNotFoundException;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FakeStripeGateway;
import com.cead.platform.support.InMemorySubscriptionRepository;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ManageSubscriptionProductsUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-09-14T00:00:00Z");
    private static final String SUB_ID = "sub_1";

    private InMemorySubscriptionRepository subscriptions;
    private FakeStripeGateway stripeGateway;
    private StripeProductCatalog catalog;
    private ManageSubscriptionProductsUseCase useCase;
    private UserId userId;

    @BeforeEach
    void setUp() {
        subscriptions = new InMemorySubscriptionRepository();
        stripeGateway = new FakeStripeGateway();
        catalog = new StripeProductCatalog(
                "price_mailchimp", "price_lusha", "price_gmail", "price_meeting", "price_bundle", "price_gcp_terraform", "price_creative_direction");
        useCase = new ManageSubscriptionProductsUseCase(subscriptions, stripeGateway, catalog);
        userId = UserId.generate();
    }

    private void seedSubscription(Set<String> products) {
        subscriptions.save(new Subscription(userId, "cus_1", SUB_ID, SubscriptionStatus.ACTIVE, products, null, NOW));
    }

    @Test
    void addingAnIndividualProductUnionsItWithWhatsAlreadyActive() {
        seedSubscription(Set.of("MAILCHIMP"));

        useCase.execute(userId, "lusha", ManageSubscriptionProductsUseCase.Action.ADD);

        assertThat(stripeGateway.currentItemsFor(SUB_ID)).containsExactlyInAnyOrder("price_mailchimp", "price_lusha");
    }

    @Test
    void addingAProductAlreadyActiveIsRejected() {
        seedSubscription(Set.of("MAILCHIMP"));

        assertThatThrownBy(() -> useCase.execute(userId, "mailchimp", ManageSubscriptionProductsUseCase.Action.ADD))
                .isInstanceOf(InvalidProductChangeException.class);
    }

    @Test
    void switchingToTheBundleReplacesEveryIndividualItem() {
        seedSubscription(Set.of("MAILCHIMP", "LUSHA"));

        useCase.execute(userId, "full_bundle", ManageSubscriptionProductsUseCase.Action.ADD);

        assertThat(stripeGateway.currentItemsFor(SUB_ID)).containsExactly("price_bundle");
    }

    @Test
    void addingAnIndividualProductWhileOnTheBundleIsRejected() {
        seedSubscription(Set.of(StripeProductCatalog.FULL_BUNDLE));

        assertThatThrownBy(() -> useCase.execute(userId, "gmail", ManageSubscriptionProductsUseCase.Action.ADD))
                .isInstanceOf(InvalidProductChangeException.class);
    }

    @Test
    void removingAProductLeavesTheRest() {
        seedSubscription(Set.of("MAILCHIMP", "LUSHA", "GMAIL"));

        useCase.execute(userId, "lusha", ManageSubscriptionProductsUseCase.Action.REMOVE);

        assertThat(stripeGateway.currentItemsFor(SUB_ID)).containsExactlyInAnyOrder("price_mailchimp", "price_gmail");
    }

    @Test
    void removingAProductThatIsNotActiveIsRejected() {
        seedSubscription(Set.of("MAILCHIMP"));

        assertThatThrownBy(() -> useCase.execute(userId, "gmail", ManageSubscriptionProductsUseCase.Action.REMOVE))
                .isInstanceOf(InvalidProductChangeException.class);
    }

    @Test
    void managingProductsWithNoExistingSubscriptionIsRejected() {
        assertThatThrownBy(() -> useCase.execute(userId, "mailchimp", ManageSubscriptionProductsUseCase.Action.ADD))
                .isInstanceOf(SubscriptionNotFoundException.class);
    }

    @Test
    void aSubscriptionRecordWithNoStripeSubscriptionIdYetIsTreatedAsNotFound() {
        // e.g. checkout was started but never completed - the Customer exists but no real Subscription does.
        subscriptions.save(new Subscription(userId, "cus_1", null, SubscriptionStatus.INACTIVE, Set.of(), null, NOW));

        assertThatThrownBy(() -> useCase.execute(userId, "mailchimp", ManageSubscriptionProductsUseCase.Action.ADD))
                .isInstanceOf(SubscriptionNotFoundException.class);
    }
}
