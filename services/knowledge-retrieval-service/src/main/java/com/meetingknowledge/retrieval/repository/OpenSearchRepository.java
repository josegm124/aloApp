package com.meetingknowledge.retrieval.repository;

import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.retrieval.model.SearchQuery;

import java.util.List;

/** codex plan section 14. Real implementation (F03) queries finkok-manual with the exact knn DSL from docs/current-rag-discovery.md. */
public interface OpenSearchRepository {
    List<KnowledgeChunk> semanticSearch(SearchQuery query);
}
