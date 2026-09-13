package com.cead.prospect.support;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.domain.model.lusha.CreditScope;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectEnrichmentResult;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * In-memory {@link LushaClient} for use-case tests.
 *
 * <p>Records every enrichment call so tests can assert the thing that costs money: how many
 * contacts were actually submitted for reveal, and after which processing steps.
 */
public class StubLushaClient implements LushaClient {

    private final List<Prospect> searchResults = new ArrayList<>();
    private final Map<String, Map<RevealField, Integer>> canRevealByContactId = new HashMap<>();
    private int creditsPerSearch = 0;
    private int creditsPerEnrichBatch = 0;
    private long creditsAvailable = 1_000_000;
    private Long creditsTotal = null;
    private CreditScope creditScope = CreditScope.UNKNOWN;

    public final List<List<String>> enrichCalls = new ArrayList<>();
    public final List<List<RevealField>> revealCalls = new ArrayList<>();
    public int creditUsageCalls = 0;

    public StubLushaClient withPreview(String id, String company, int revealCredits, String... has) {
        searchResults.add(
                new Prospect(
                        id, "First" + id, "Last" + id, "First" + id + " Last" + id,
                        "CTO", List.of("Engineering"), "C-Level",
                        "co-" + company, company, company.toLowerCase() + ".com", "Software",
                        "United States", "TX", "Austin", null,
                        null, null, null, List.of(),
                        null, null, null, List.of(),
                        false, List.of(has), revealCredits, null, null));
        return this;
    }

    /** Registers the exact per-field reveal cost Lusha's {@code canReveal} would report for a contact. */
    public StubLushaClient withCanReveal(String contactId, RevealField field, int credits) {
        canRevealByContactId.computeIfAbsent(contactId, id -> new EnumMap<>(RevealField.class)).put(field, credits);
        return this;
    }

    public StubLushaClient withSearchCredits(int credits) {
        this.creditsPerSearch = credits;
        return this;
    }

    public StubLushaClient withEnrichCredits(int credits) {
        this.creditsPerEnrichBatch = credits;
        return this;
    }

    public StubLushaClient withCreditsAvailable(long credits) {
        this.creditsAvailable = credits;
        return this;
    }

    public StubLushaClient withCreditsTotal(Long credits) {
        this.creditsTotal = credits;
        return this;
    }

    public StubLushaClient withCreditScope(CreditScope scope) {
        this.creditScope = scope;
        return this;
    }

    @Override
    public ProspectSearchResult search(ProspectSearchCriteria criteria, int page, int pageSize) {
        int from = Math.min(page * pageSize, searchResults.size());
        int to = Math.min(from + pageSize, searchResults.size());
        List<Prospect> pageResults = searchResults.subList(from, to);
        return new ProspectSearchResult(
                "req-" + page, pageResults, page, pageSize, searchResults.size(),
                pageResults.isEmpty() ? 0 : creditsPerSearch, canRevealByContactId);
    }

    @Override
    public ProspectEnrichmentResult enrich(List<String> contactIds, List<RevealField> reveal) {
        enrichCalls.add(List.copyOf(contactIds));
        revealCalls.add(List.copyOf(reveal));

        List<Prospect> enriched =
                contactIds.stream()
                        .map(
                                id ->
                                        new Prospect(
                                                id, null, null, null, null, List.of(), null,
                                                null, null, null, null, null, null, null, null,
                                                "user" + id + "@example.com", "work", "high",
                                                List.of(),
                                                "+15550000000", "mobile", false, List.of(),
                                                true, List.of(), 0, null, null))
                        .toList();

        return new ProspectEnrichmentResult("enrich-req", enriched, creditsPerEnrichBatch);
    }

    @Override
    public List<FilterValue> filterValues(String filterType, String query) {
        return List.of(new FilterValue("Director", 4), new FilterValue("Vice President", 5));
    }

    @Override
    public ProviderCreditUsage getCreditUsage() {
        creditUsageCalls++;
        return new ProviderCreditUsage(creditsTotal, null, creditsAvailable, creditScope, Instant.now());
    }

    /** Total contacts submitted for reveal across every batch — i.e. what the run paid for. */
    public int totalContactsEnriched() {
        return enrichCalls.stream().mapToInt(List::size).sum();
    }
}
