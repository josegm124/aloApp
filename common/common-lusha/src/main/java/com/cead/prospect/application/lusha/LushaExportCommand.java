package com.cead.prospect.application.lusha;

import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;

/**
 * Input to a Lusha prospect export.
 *
 * @param reveal which data to unlock. <b>Empty means search only</b> — no contact details, and no
 *     per-field reveal charges. This is the safe default and the caller must opt in to spending.
 * @param maxRevealCredits refuse the run if the estimated reveal cost exceeds this. Null falls back
 *     to configuration.
 */
public record LushaExportCommand(
        ProspectSearchCriteria criteria,
        List<RevealField> reveal,
        DeduplicationField deduplicateBy,
        Integer maxResults,
        Integer maxRevealCredits) {

    public LushaExportCommand {
        reveal = reveal == null ? List.of() : List.copyOf(reveal);
        deduplicateBy = deduplicateBy == null ? DeduplicationField.NONE : deduplicateBy;
    }

    /** True when the run will spend reveal credits. */
    public boolean wantsEnrichment() {
        return !reveal.isEmpty();
    }
}
