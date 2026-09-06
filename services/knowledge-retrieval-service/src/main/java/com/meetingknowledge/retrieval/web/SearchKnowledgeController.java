package com.meetingknowledge.retrieval.web;

import com.meetingknowledge.retrieval.tool.SearchKnowledgeTool;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * Temporary transport standing in for real MCP Streamable HTTP (codex plan section 10) until
 * F04 wires an actual MCP client/server pair. Exposes exactly the search_knowledge contract
 * (section 9) so backend/McpKnowledgeRetriever can be built and tested against this shape
 * without waiting on MCP library integration.
 */
@RestController
public class SearchKnowledgeController {

    private final SearchKnowledgeTool searchKnowledgeTool;

    public SearchKnowledgeController(SearchKnowledgeTool searchKnowledgeTool) {
        this.searchKnowledgeTool = searchKnowledgeTool;
    }

    @PostMapping("/tools/search_knowledge")
    public SearchKnowledgeResponse searchKnowledge(
            @RequestBody SearchKnowledgeRequest request,
            @RequestHeader(value = "X-Request-Id", required = false) String requestId) {
        // codex plan section 21: propagate the backend's requestId so logs correlate across processes.
        MDC.put("requestId", requestId != null ? requestId : UUID.randomUUID().toString());
        try {
            if (request.question() == null || request.question().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "question must not be blank");
            }
            return new SearchKnowledgeResponse(searchKnowledgeTool.searchKnowledge(request.question()));
        } finally {
            MDC.remove("requestId");
        }
    }
}
