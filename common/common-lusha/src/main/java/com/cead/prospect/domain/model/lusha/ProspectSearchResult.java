package com.cead.prospect.domain.model.lusha;

import java.util.List;
import java.util.Map;

/**
 * One page of prospect search results.
 *
 * <p>{@code requestId} and {@code creditsCharged} are carried through because Lusha reports actual
 * spend per request; recording it is the only way to reconcile an export against the account's
 * credit usage afterwards.
 *
 * @param canRevealByContactId per-contact, per-field reveal cost exactly as Lusha's {@code
 *     canReveal} reported it for this search - the raw basis F005's SaaS quote/reveal capabilities
 *     need. {@link Prospect#estimatedRevealCredits()} collapses this into one summed total across
 *     every revealable field, which is not enough to quote a specific subset of fields (email only,
 *     say) without overstating cost - this field preserves the breakdown that collapse loses,
 *     without changing {@link Prospect} itself (a shared, cross-product type this module must not
 *     touch). Empty for a contact with nothing revealable, absent entries mean "not offered for
 *     this contact" - never assumed to cost anything.
 */
public record ProspectSearchResult(
        String requestId,
        List<Prospect> prospects,
        int page,
        int pageSize,
        Integer totalAvailable,
        int creditsCharged,
        Map<String, Map<RevealField, Integer>> canRevealByContactId) {

    public ProspectSearchResult {
        prospects = prospects == null ? List.of() : List.copyOf(prospects);
        canRevealByContactId = canRevealByContactId == null ? Map.of() : Map.copyOf(canRevealByContactId);
    }

    /** A short page means there is nothing more to fetch — and no reason to pay for another call. */
    public boolean isLastPage() {
        return prospects.size() < pageSize;
    }
}
