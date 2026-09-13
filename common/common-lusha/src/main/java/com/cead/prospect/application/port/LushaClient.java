package com.cead.prospect.application.port;

import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectEnrichmentResult;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;

/**
 * Outbound port for Lusha.
 *
 * <p>Search and enrichment are separate methods, deliberately. Lusha offers a combined
 * {@code search-and-enrich} call, but it bills twice per result — once for the search and again per
 * revealed field — for every record, whether or not that record turns out to be worth having. The
 * two-step flow lets this application search cheaply, discard what does not fit, and pay to unlock
 * only the remainder. That is the single most effective credit control available, so it is built
 * into the port rather than left as a runtime option.
 */
public interface LushaClient {

    /**
     * Searches for contacts matching the criteria. Returns non-personal previews: no email, no
     * phone. Each returned result carries a search charge, so paging is bounded by configuration.
     */
    ProspectSearchResult search(ProspectSearchCriteria criteria, int page, int pageSize);

    /**
     * Unlocks the requested fields for the given contact ids. <strong>This spends credits.</strong>
     *
     * <p>Implementations must never retry this call: a repeat after an ambiguous failure risks being
     * charged twice for the same contacts.
     *
     * @param contactIds at most 100 ids, per Lusha's limit
     */
    ProspectEnrichmentResult enrich(List<String> contactIds, List<RevealField> reveal);

    /**
     * Lists the values Lusha accepts for a contact filter, e.g. {@code seniority}.
     *
     * <p>Free discovery: it consumes no credits, which is what makes it safe to call for validation
     * before a paid search.
     */
    List<FilterValue> filterValues(String filterType, String query);

    /**
     * Reads the current account's live Lusha credit balance/plan/pricing - never consumes credits
     * itself. This is provider-owned state: the result is a snapshot, never cached by this
     * application as if it were an authoritative ledger (see {@link ProviderCreditUsage}).
     */
    ProviderCreditUsage getCreditUsage();

    /**
     * One accepted filter value. {@code id} is present for filters Lusha keys numerically (such as
     * seniority) and null for the rest.
     */
    record FilterValue(String label, Integer id) {}

    /** Convenience for callers that only need previews of a fixed size. */
    default List<Prospect> searchProspects(ProspectSearchCriteria criteria, int page, int pageSize) {
        return search(criteria, page, pageSize).prospects();
    }
}
