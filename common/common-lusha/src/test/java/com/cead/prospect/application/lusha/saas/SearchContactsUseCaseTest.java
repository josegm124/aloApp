package com.cead.prospect.application.lusha.saas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.support.StubLushaClient;
import java.util.List;
import org.junit.jupiter.api.Test;

class SearchContactsUseCaseTest {

    private final StubLushaClient client = new StubLushaClient();
    private final SearchContactsUseCase useCase = new SearchContactsUseCase(client);

    private ProspectSearchCriteria jobTitleCriteria() {
        return new ProspectSearchCriteria(List.of("CTO"), null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void emptyFilterIsRejectedBeforeAnyProviderCall() {
        assertThatThrownBy(() -> useCase.execute(new SearchContactsCommand(new ProspectSearchCriteria(
                        null, null, null, null, null, null, null, null, null, null, null),
                0, 25)))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void returnsProviderResultAndBillingMetadataUnchanged() {
        client.withPreview("c1", "Acme", 6, "emails", "phones").withSearchCredits(3);

        ProspectSearchResult result = useCase.execute(new SearchContactsCommand(jobTitleCriteria(), 0, 25));

        assertThat(result.prospects()).hasSize(1);
        assertThat(result.creditsCharged()).isEqualTo(3);
    }

    @Test
    void preservesPerContactPerFieldCanRevealBreakdown() {
        client.withPreview("c1", "Acme", 0, "emails", "phones")
                .withCanReveal("c1", RevealField.EMAILS, 1)
                .withCanReveal("c1", RevealField.PHONES, 5);

        ProspectSearchResult result = useCase.execute(new SearchContactsCommand(jobTitleCriteria(), 0, 25));

        assertThat(result.canRevealByContactId().get("c1")).containsEntry(RevealField.EMAILS, 1).containsEntry(RevealField.PHONES, 5);
    }
}
