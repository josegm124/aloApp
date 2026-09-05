package com.cead.prospect.domain.model.lusha;

import java.util.List;

/**
 * One page of prospect search results.
 *
 * <p>{@code requestId} and {@code creditsCharged} are carried through because Lusha reports actual
 * spend per request; recording it is the only way to reconcile an export against the account's
 * credit usage afterwards.
 */
public record ProspectSearchResult(
        String requestId,
        List<Prospect> prospects,
        int page,
        int pageSize,
        Integer totalAvailable,
        int creditsCharged) {

    public ProspectSearchResult {
        prospects = prospects == null ? List.of() : List.copyOf(prospects);
    }

    /** A short page means there is nothing more to fetch — and no reason to pay for another call. */
    public boolean isLastPage() {
        return prospects.size() < pageSize;
    }
}
