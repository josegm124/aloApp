package com.meetingknowledge.retrieval.tool;

import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.retrieval.service.KnowledgeSearchService;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * codex plan section 9/13. Transport-agnostic: does not know whether it is being called over
 * MCP Streamable HTTP (real transport, F04) or the temporary REST controller used in this
 * skeleton phase (see web.SearchKnowledgeController). One call = one question, no batching.
 */
@Component
public class SearchKnowledgeTool {

    private final KnowledgeSearchService knowledgeSearchService;

    public SearchKnowledgeTool(KnowledgeSearchService knowledgeSearchService) {
        this.knowledgeSearchService = knowledgeSearchService;
    }

    public List<KnowledgeChunk> searchKnowledge(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question must not be blank");
        }
        return knowledgeSearchService.search(question);
    }
}
