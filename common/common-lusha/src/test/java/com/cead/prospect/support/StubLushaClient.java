package com.cead.prospect.support;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectEnrichmentResult;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.ArrayList;
import java.util.List;

/**
 * In-memory {@link LushaClient} for use-case tests.
 *
 * <p>Records every enrichment call so tests can assert the thing that costs money: how many
 * contacts were actually submitted for reveal, and after which processing steps.
 */
public class StubLushaClient implements LushaClient {

    private final List<Prospect> searchResults = new ArrayList<>();
    private int creditsPerSearch = 0;
    private int creditsPerEnrichBatch = 0;

    public final List<List<String>> enrichCalls = new ArrayList<>();
    public final List<List<RevealField>> revealCalls = new ArrayList<>();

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

    public StubLushaClient withSearchCredits(int credits) {
        this.creditsPerSearch = credits;
        return this;
    }

    public StubLushaClient withEnrichCredits(int credits) {
        this.creditsPerEnrichBatch = credits;
        return this;
    }

    @Override
    public ProspectSearchResult search(ProspectSearchCriteria criteria, int page, int pageSize) {
        int from = Math.min(page * pageSize, searchResults.size());
        int to = Math.min(from + pageSize, searchResults.size());
        List<Prospect> pageResults = searchResults.subList(from, to);
        return new ProspectSearchResult(
                "req-" + page, pageResults, page, pageSize, searchResults.size(),
                pageResults.isEmpty() ? 0 : creditsPerSearch);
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

    /** Total contacts submitted for reveal across every batch — i.e. what the run paid for. */
    public int totalContactsEnriched() {
        return enrichCalls.stream().mapToInt(List::size).sum();
    }
}
