package com.cead.prospect.lambda;

import com.cead.prospect.application.lusha.saas.ContactRevealSelection;
import com.cead.prospect.application.lusha.saas.QuoteContactRevealCommand;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public record LushaQuoteLambdaRequest(List<ContactRevealSelectionRequest> contacts, List<String> requestedFields) {

    /** {@code canReveal} entries the caller resends verbatim from a prior search response. */
    public record CanRevealEntryRequest(String field, Integer credits) {}

    public record ContactRevealSelectionRequest(String contactId, List<CanRevealEntryRequest> canReveal) {}

    public QuoteContactRevealCommand toCommand() {
        List<ContactRevealSelection> selections =
                contacts == null ? List.of() : contacts.stream().map(LushaQuoteLambdaRequest::toSelection).toList();
        return new QuoteContactRevealCommand(selections, LushaRevealFields.parseRequired(requestedFields));
    }

    /**
     * An unrecognized {@code canReveal} field is dropped, not rejected: it simply cannot ever
     * contribute cost (aloApp's V1 reveal scope only models EMAILS/PHONES), which can only
     * understate this specific field's own reveal cost, never cause an over-spend - unlike
     * {@code requestedFields}, which is parsed strictly (see {@link LushaRevealFields}).
     */
    static ContactRevealSelection toSelection(ContactRevealSelectionRequest request) {
        Map<RevealField, Integer> canReveal = new EnumMap<>(RevealField.class);
        if (request.canReveal() != null) {
            for (CanRevealEntryRequest entry : request.canReveal()) {
                RevealField field = parseLenient(entry.field());
                if (field != null && entry.credits() != null) {
                    canReveal.put(field, entry.credits());
                }
            }
        }
        return new ContactRevealSelection(request.contactId(), canReveal);
    }

    private static RevealField parseLenient(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return RevealField.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
