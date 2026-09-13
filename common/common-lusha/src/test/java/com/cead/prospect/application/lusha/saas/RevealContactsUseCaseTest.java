package com.cead.prospect.application.lusha.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.support.StubLushaClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RevealContactsUseCaseTest {

    private final StubLushaClient client = new StubLushaClient();
    private final RevealContactsUseCase useCase = new RevealContactsUseCase(client);

    private ContactRevealSelection emailOnlyContact(String id) {
        return new ContactRevealSelection(id, Map.of(RevealField.EMAILS, 1));
    }

    @Test
    void missingConfirmSpendBlocksBeforeAnyProviderCall() {
        assertThatThrownBy(
                        () ->
                                useCase.execute(
                                        new RevealContactsCommand(
                                                List.of(emailOnlyContact("c1")), List.of(RevealField.EMAILS), false, 10)))
                .isInstanceOf(CreditConfirmationRequiredException.class);
        assertThat(client.enrichCalls).isEmpty();
        assertThat(client.creditUsageCalls).isZero();
    }

    @Test
    void costExceedingMaxCreditsBlocksWithCreditCostChanged() {
        client.withCreditsAvailable(1000);

        assertThatThrownBy(
                        () ->
                                useCase.execute(
                                        new RevealContactsCommand(
                                                List.of(emailOnlyContact("c1")), List.of(RevealField.EMAILS), true, 0)))
                .isInstanceOfSatisfying(
                        CreditCostChangedException.class,
                        e -> {
                            assertThat(e.quotedCredits()).isZero();
                            assertThat(e.currentRequiredCredits()).isEqualTo(1);
                        });
        assertThat(client.enrichCalls).isEmpty();
    }

    @Test
    void insufficientProviderCreditsBlocksWithProviderCreditsExhausted() {
        client.withCreditsAvailable(0);

        assertThatThrownBy(
                        () ->
                                useCase.execute(
                                        new RevealContactsCommand(
                                                List.of(emailOnlyContact("c1")), List.of(RevealField.EMAILS), true, 10)))
                .isInstanceOfSatisfying(
                        ProviderCreditsExhaustedException.class,
                        e -> {
                            assertThat(e.requiredCredits()).isEqualTo(1);
                            assertThat(e.availableCredits()).isZero();
                        });
        assertThat(client.enrichCalls).isEmpty();
    }

    @Test
    void successfulRevealReturnsActualCreditsChargedDistinctFromEstimate() {
        client.withCreditsAvailable(1000).withEnrichCredits(1);

        LushaRevealResult result =
                useCase.execute(new RevealContactsCommand(List.of(emailOnlyContact("c1")), List.of(RevealField.EMAILS), true, 10));

        assertThat(result.estimatedCredits()).isEqualTo(1);
        assertThat(result.creditsCharged()).isEqualTo(1);
        assertThat(client.enrichCalls).containsExactly(List.of("c1"));
    }

    @Test
    void queriesProviderCreditUsageBeforeAndAfterExecution() {
        client.withCreditsAvailable(1000).withEnrichCredits(1);

        useCase.execute(new RevealContactsCommand(List.of(emailOnlyContact("c1")), List.of(RevealField.EMAILS), true, 10));

        assertThat(client.creditUsageCalls).isEqualTo(2);
    }

    @Test
    void internalProviderCallsNeverDoubleCountEstimatedCost() {
        client.withCreditsAvailable(1000).withEnrichCredits(1);
        // Two contacts, each costing 1 for email - estimate must be exactly 2, not more.
        LushaRevealResult result =
                useCase.execute(
                        new RevealContactsCommand(
                                List.of(emailOnlyContact("c1"), emailOnlyContact("c2")), List.of(RevealField.EMAILS), true, 10));

        assertThat(result.estimatedCredits()).isEqualTo(2);
        assertThat(client.enrichCalls).hasSize(1);
        assertThat(client.enrichCalls.get(0)).containsExactly("c1", "c2");
    }
}
