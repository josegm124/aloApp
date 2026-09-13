package com.cead.prospect.application.lusha.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.support.StubLushaClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class QuoteContactRevealUseCaseTest {

    private final StubLushaClient client = new StubLushaClient();
    private final QuoteContactRevealUseCase useCase = new QuoteContactRevealUseCase(client);

    @Test
    void estimatesOnlyTheRequestedFieldsNotEveryAvailableOne() {
        client.withCreditsAvailable(1000);
        ContactRevealSelection contact =
                new ContactRevealSelection("c1", Map.of(RevealField.EMAILS, 1, RevealField.PHONES, 5));

        LushaQuote quote = useCase.execute(new QuoteContactRevealCommand(List.of(contact), List.of(RevealField.EMAILS)));

        assertThat(quote.estimatedCredits()).isEqualTo(1); // not 6 - phones was not requested
        assertThat(quote.creditsAvailable()).isEqualTo(1000);
        assertThat(quote.creditsAvailableAfter()).isEqualTo(999);
        assertThat(quote.requiresConfirmation()).isTrue();
    }

    @Test
    void aFieldNotOfferedForAContactContributesNothing() {
        client.withCreditsAvailable(100);
        // c1 can only reveal email - no phones entry at all.
        ContactRevealSelection contact = new ContactRevealSelection("c1", Map.of(RevealField.EMAILS, 1));

        LushaQuote quote =
                useCase.execute(new QuoteContactRevealCommand(List.of(contact), List.of(RevealField.EMAILS, RevealField.PHONES)));

        assertThat(quote.estimatedCredits()).isEqualTo(1);
    }

    @Test
    void neverPerformsAReveal() {
        client.withCreditsAvailable(100);
        ContactRevealSelection contact = new ContactRevealSelection("c1", Map.of(RevealField.EMAILS, 1));

        useCase.execute(new QuoteContactRevealCommand(List.of(contact), List.of(RevealField.EMAILS)));

        assertThat(client.enrichCalls).isEmpty();
    }

    @Test
    void zeroEstimateDoesNotRequireConfirmation() {
        client.withCreditsAvailable(100);
        ContactRevealSelection contact = new ContactRevealSelection("c1", Map.of());

        LushaQuote quote = useCase.execute(new QuoteContactRevealCommand(List.of(contact), List.of(RevealField.EMAILS)));

        assertThat(quote.estimatedCredits()).isZero();
        assertThat(quote.requiresConfirmation()).isFalse();
    }

    @Test
    void rejectsAnEmptyContactListBeforeAnyProviderCall() {
        assertThatThrownBy(() -> useCase.execute(new QuoteContactRevealCommand(List.of(), List.of(RevealField.EMAILS))))
                .isInstanceOf(ValidationException.class);
        assertThat(client.creditUsageCalls).isZero();
    }
}
