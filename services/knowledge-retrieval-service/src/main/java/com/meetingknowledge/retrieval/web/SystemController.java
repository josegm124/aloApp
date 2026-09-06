package com.meetingknowledge.retrieval.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * Free, side-effect-free checks (mirrors aloApp's SystemController pattern). Lets an MCP wrapper
 * (mcp/knowledge-mcp) confirm this process is up and configured before calling search_knowledge -
 * neither endpoint contacts OpenSearch or the embedding-service.
 */
@RestController
@RequestMapping("/system")
public class SystemController {

    private final String openSearchPassword;

    public SystemController(@Value("${mka.opensearch.password:}") String openSearchPassword) {
        this.openSearchPassword = openSearchPassword;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "application", "knowledge-retrieval-service",
                "timestamp", Instant.now().toString());
    }

    @GetMapping("/configuration")
    public Map<String, Object> configuration() {
        boolean opensearchPasswordConfigured = openSearchPassword != null && !openSearchPassword.isBlank();
        return Map.of(
                "allConfigured", opensearchPasswordConfigured,
                "opensearchPasswordConfigured", opensearchPasswordConfigured);
    }
}
