package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.exception.ValidationException;
import org.springframework.stereotype.Service;

/**
 * F005's {@code searchContacts} capability. Search is never assumed free (F005 planning §13) - the
 * result's own {@code creditsCharged}/{@code canRevealByContactId} carry whatever the provider
 * actually reported for this call.
 */
@Service
public class SearchContactsUseCase {

    private final LushaClient lushaClient;

    public SearchContactsUseCase(LushaClient lushaClient) {
        this.lushaClient = lushaClient;
    }

    public ProspectSearchResult execute(SearchContactsCommand command) {
        if (command.criteria() == null || command.criteria().isEmpty()) {
            throw new ValidationException(
                    "At least one search filter is required. An unfiltered prospect search would match"
                            + " Lusha's entire database and every returned result may be billed.");
        }
        return lushaClient.search(command.criteria(), command.page(), command.pageSize());
    }
}
