package com.cead.prospect.lambda;

import com.cead.prospect.application.lusha.saas.ContactRevealSelection;
import com.cead.prospect.application.lusha.saas.RevealContactsCommand;
import java.util.List;

public record LushaRevealLambdaRequest(
        List<LushaQuoteLambdaRequest.ContactRevealSelectionRequest> contacts,
        List<String> requestedFields,
        Boolean confirmSpend,
        Integer maxCredits) {

    public RevealContactsCommand toCommand() {
        List<ContactRevealSelection> selections =
                contacts == null ? List.of() : contacts.stream().map(LushaQuoteLambdaRequest::toSelection).toList();
        return new RevealContactsCommand(
                selections,
                LushaRevealFields.parseRequired(requestedFields),
                confirmSpend != null && confirmSpend,
                maxCredits == null ? 0 : maxCredits);
    }
}
