package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FakeStripeGateway;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryStripeEventRepository;
import com.cead.platform.support.InMemorySubscriptionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProcessStripeWebhookUseCaseTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private static final String CUSTOMER_ID = "cus_1";

    private InMemorySubscriptionRepository subscriptions;
    private InMemoryEntitlementRepository entitlements;
    private InMemoryStripeEventRepository stripeEvents;
    private InMemoryAuditRepository audit;
    private FakeStripeGateway stripeGateway;
    private ProcessStripeWebhookUseCase useCase;
    private UserId userId;

    @BeforeEach
    void setUp() {
        subscriptions = new InMemorySubscriptionRepository();
        entitlements = new InMemoryEntitlementRepository();
        stripeEvents = new InMemoryStripeEventRepository();
        audit = new InMemoryAuditRepository();
        stripeGateway = new FakeStripeGateway();
        StripeProductCatalog catalog =
                new StripeProductCatalog(
                        "price_mailchimp", "price_lusha", "price_gmail", "price_meeting", "price_bundle", "price_gcp_terraform", "price_creative_direction");
        useCase = new ProcessStripeWebhookUseCase(stripeGateway, stripeEvents, subscriptions, entitlements, catalog, audit, CLOCK);
        userId = UserId.generate();
        stripeGateway.registerCustomer(userId, CUSTOMER_ID);
    }

    private static String checkoutCompletedPayload(String eventId, String clientReferenceId, String paymentStatus) {
        return """
                {
                  "id": "%s",
                  "object": "event",
                  "api_version": "2026-08-26.dahlia",
                  "type": "checkout.session.completed",
                  "data": {
                    "object": {
                      "id": "cs_1",
                      "object": "checkout.session",
                      "client_reference_id": "%s",
                      "customer": "%s",
                      "subscription": "sub_1",
                      "payment_status": "%s"
                    }
                  }
                }
                """
                .formatted(eventId, clientReferenceId, CUSTOMER_ID, paymentStatus);
    }

    private static String subscriptionEventPayload(String eventId, String type, String status, String... priceIds) {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < priceIds.length; i++) {
            if (i > 0) items.append(",");
            items.append(
                    """
                    {"id": "si_%d", "object": "subscription_item", "price": {"id": "%s", "object": "price"}, "current_period_end": 1760000000}
                    """
                            .formatted(i, priceIds[i]));
        }
        return """
                {
                  "id": "%s",
                  "object": "event",
                  "api_version": "2026-08-26.dahlia",
                  "type": "%s",
                  "data": {
                    "object": {
                      "id": "sub_1",
                      "object": "subscription",
                      "customer": "%s",
                      "status": "%s",
                      "items": { "object": "list", "data": [%s] }
                    }
                  }
                }
                """
                .formatted(eventId, type, CUSTOMER_ID, status, items);
    }

    private static String invoicePayload(String eventId, String type) {
        return """
                {
                  "id": "%s",
                  "object": "event",
                  "api_version": "2026-08-26.dahlia",
                  "type": "%s",
                  "data": { "object": { "id": "in_1", "object": "invoice", "customer": "%s" } }
                }
                """
                .formatted(eventId, type, CUSTOMER_ID);
    }

    @Test
    void checkoutCompletedAttachesTheStripeSubscriptionIdToOurRecord() {
        useCase.execute(checkoutCompletedPayload("evt_1", userId.value(), "paid"), "sig", "whsec_test");

        Subscription saved = subscriptions.find(userId).orElseThrow();
        assertThat(saved.stripeSubscriptionId()).isEqualTo("sub_1");
    }

    @Test
    void checkoutCompletedWithUnpaidStatusDoesNotFulfilYet() {
        useCase.execute(checkoutCompletedPayload("evt_1", userId.value(), "unpaid"), "sig", "whsec_test");

        assertThat(subscriptions.find(userId)).isEmpty();
    }

    @Test
    void subscriptionActiveGrantsExactlyTheEntitledProducts() {
        useCase.execute(subscriptionEventPayload("evt_2", "customer.subscription.updated", "active", "price_mailchimp", "price_lusha"), "sig", "whsec_test");

        assertThat(entitlements.find(userId, "MAILCHIMP")).contains(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));
        assertThat(entitlements.find(userId, "LUSHA")).contains(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));
        assertThat(entitlements.find(userId, "GMAIL")).contains(new Entitlement(userId, "GMAIL", EntitlementStatus.INACTIVE));
        assertThat(entitlements.find(userId, "MEETING")).contains(new Entitlement(userId, "MEETING", EntitlementStatus.INACTIVE));

        Subscription saved = subscriptions.find(userId).orElseThrow();
        assertThat(saved.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(saved.products()).containsExactlyInAnyOrder("MAILCHIMP", "LUSHA");
        assertThat(saved.currentPeriodEnd()).isEqualTo(Instant.ofEpochSecond(1760000000));
    }

    @Test
    void fullBundleGrantsEveryBundleProductButNeitherGcpTerraformNorCreativeDirection() {
        useCase.execute(subscriptionEventPayload("evt_3", "customer.subscription.updated", "active", "price_bundle"), "sig", "whsec_test");

        for (String product : java.util.List.of("MAILCHIMP", "LUSHA", "GMAIL", "MEETING")) {
            assertThat(entitlements.find(userId, product)).contains(new Entitlement(userId, product, EntitlementStatus.ACTIVE));
        }
        // GCP_TERRAFORM/CREATIVE_DIRECTION are standalone paid products, deliberately not part of
        // FULL_BUNDLE - see StripeProductCatalog's class javadoc.
        assertThat(entitlements.find(userId, "GCP_TERRAFORM")).contains(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.INACTIVE));
        assertThat(entitlements.find(userId, "CREATIVE_DIRECTION"))
                .contains(new Entitlement(userId, "CREATIVE_DIRECTION", EntitlementStatus.INACTIVE));
    }

    @Test
    void aStandaloneGcpTerraformSubscriptionIsActuallySyncedNotJustTheOriginalFourProducts() {
        useCase.execute(
                subscriptionEventPayload("evt_gcp_terraform", "customer.subscription.updated", "active", "price_gcp_terraform"), "sig", "whsec_test");

        assertThat(entitlements.find(userId, "GCP_TERRAFORM")).contains(new Entitlement(userId, "GCP_TERRAFORM", EntitlementStatus.ACTIVE));
    }

    @Test
    void aStandaloneCreativeDirectionSubscriptionIsActuallySynced() {
        useCase.execute(
                subscriptionEventPayload("evt_creative_direction", "customer.subscription.updated", "active", "price_creative_direction"),
                "sig",
                "whsec_test");

        assertThat(entitlements.find(userId, "CREATIVE_DIRECTION"))
                .contains(new Entitlement(userId, "CREATIVE_DIRECTION", EntitlementStatus.ACTIVE));
    }

    @Test
    void pastDueRevokesNoEntitlementsButRecordsTheStatus() {
        useCase.execute(subscriptionEventPayload("evt_4", "customer.subscription.updated", "past_due", "price_mailchimp"), "sig", "whsec_test");

        assertThat(subscriptions.find(userId).orElseThrow().status()).isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(entitlements.find(userId, "MAILCHIMP")).contains(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.INACTIVE));
    }

    @Test
    void subscriptionDeletedRevokesEveryEntitlement() {
        useCase.execute(subscriptionEventPayload("evt_5a", "customer.subscription.updated", "active", "price_mailchimp", "price_lusha"), "sig", "whsec_test");
        useCase.execute(subscriptionEventPayload("evt_5b", "customer.subscription.deleted", "canceled", "price_mailchimp", "price_lusha"), "sig", "whsec_test");

        assertThat(entitlements.find(userId, "MAILCHIMP")).contains(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.INACTIVE));
        assertThat(entitlements.find(userId, "LUSHA")).contains(new Entitlement(userId, "LUSHA", EntitlementStatus.INACTIVE));
        assertThat(subscriptions.find(userId).orElseThrow().status()).isEqualTo(SubscriptionStatus.CANCELED);
    }

    @Test
    void aDuplicateEventDeliveryIsANoOp() {
        String payload = subscriptionEventPayload("evt_6", "customer.subscription.updated", "active", "price_mailchimp");

        useCase.execute(payload, "sig", "whsec_test");
        int recordsAfterFirst = audit.records().size();
        useCase.execute(payload, "sig", "whsec_test"); // same eventId, delivered twice

        assertThat(audit.records()).hasSize(recordsAfterFirst); // no second audit entry, no reprocessing
    }

    @Test
    void invoicePaidAndPaymentFailedAreAuditedAgainstTheResolvedUser() {
        useCase.execute(invoicePayload("evt_7", "invoice.paid"), "sig", "whsec_test");
        useCase.execute(invoicePayload("evt_8", "invoice.payment_failed"), "sig", "whsec_test");

        assertThat(audit.records()).hasSize(2);
        assertThat(audit.records().get(0).userId()).isEqualTo(userId.value());
        assertThat(audit.records().get(0).success()).isTrue();
        assertThat(audit.records().get(1).success()).isFalse();
    }

    @Test
    void anUnrecognizedEventTypeIsIgnoredWithoutError() {
        String payload =
                """
                { "id": "evt_9", "object": "event", "type": "customer.created", "data": { "object": { "id": "cus_2", "object": "customer" } } }
                """;

        useCase.execute(payload, "sig", "whsec_test");

        assertThat(audit.records()).isEmpty();
    }

    @Test
    void anEventForAnUnknownCustomerIsAuditedAsUnattributedRatherThanFailing() {
        String payload = subscriptionEventPayload("evt_10", "customer.subscription.updated", "active", "price_mailchimp")
                .replace(CUSTOMER_ID, "cus_never_registered");

        useCase.execute(payload, "sig", "whsec_test");

        assertThat(audit.records()).hasSize(1);
        assertThat(audit.records().get(0).userId()).isEqualTo("unknown");
        assertThat(audit.records().get(0).success()).isFalse();
    }
}
