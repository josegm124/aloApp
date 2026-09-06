package com.meetingknowledge.common.model;

import java.util.Map;

/**
 * A single retrieved chunk, as returned by the search_knowledge contract (docs/contracts.md).
 * Shared between knowledge-backend and knowledge-retrieval-service so the wire shape exists in
 * exactly one place.
 */
public record KnowledgeChunk(
        String id,
        String text,
        Double score,
        String source,
        String document,
        Map<String, Object> metadata
) {
}
