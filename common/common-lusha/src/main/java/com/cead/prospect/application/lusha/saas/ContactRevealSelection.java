package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.Map;

/**
 * One contact's per-field reveal cost, exactly as a prior {@code searchContacts} response reported
 * it (see {@code ProspectSearchResult#canRevealByContactId()}). aloApp's backend is deliberately
 * stateless across the search -&gt; quote -&gt; reveal sequence - no DynamoDB cache, no server-side
 * search-result ledger - so the caller (MCP/frontend) resends this exact data with both the quote
 * and the reveal request. A field absent from {@code canReveal} is simply not revealable for that
 * contact and never contributes to cost - never assumed.
 */
public record ContactRevealSelection(String contactId, Map<RevealField, Integer> canReveal) {

    public ContactRevealSelection {
        canReveal = canReveal == null ? Map.of() : Map.copyOf(canReveal);
    }
}
