package com.cead.prospect.domain.model.lusha;

import java.util.List;

/** Outcome of one enrichment batch, including the credits Lusha actually charged. */
public record ProspectEnrichmentResult(
        String requestId, List<Prospect> prospects, int creditsCharged) {

    public ProspectEnrichmentResult {
        prospects = prospects == null ? List.of() : List.copyOf(prospects);
    }
}
