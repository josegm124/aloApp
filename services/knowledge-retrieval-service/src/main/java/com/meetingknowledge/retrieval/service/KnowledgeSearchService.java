package com.meetingknowledge.retrieval.service;

import com.meetingknowledge.retrieval.embedding.QueryEmbeddingProvider;
import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.retrieval.model.SearchQuery;
import com.meetingknowledge.retrieval.repository.OpenSearchRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * codex plan section 13. Embeds the question (Case B, no neural-search pipeline in this
 * OpenSearch instance - see docs/current-rag-discovery.md) then delegates the search.
 */
@Service
public class KnowledgeSearchService {

    private final QueryEmbeddingProvider queryEmbeddingProvider;
    private final OpenSearchRepository openSearchRepository;
    private final int topK;

    public KnowledgeSearchService(
            QueryEmbeddingProvider queryEmbeddingProvider,
            OpenSearchRepository openSearchRepository,
            @Value("${mka.retrieval.top-k}") int topK) {
        this.queryEmbeddingProvider = queryEmbeddingProvider;
        this.openSearchRepository = openSearchRepository;
        this.topK = topK;
    }

    public List<KnowledgeChunk> search(String question) {
        float[] vector = queryEmbeddingProvider.embed(question);
        SearchQuery query = new SearchQuery(question, vector, topK);
        return openSearchRepository.semanticSearch(query);
    }
}
