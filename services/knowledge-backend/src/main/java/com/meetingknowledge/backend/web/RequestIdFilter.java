package com.meetingknowledge.backend.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.GenericFilterBean;

import java.io.IOException;
import java.util.UUID;

/**
 * codex plan section 21: every request gets a requestId, propagated Web -> Backend -> MCP via
 * MDC (so nested logging - McpKnowledgeRetriever, AnthropicLlmClient - doesn't need the frozen
 * KnowledgeEngine/LlmClient interfaces to carry it as a parameter) and forwarded as the
 * X-Request-Id header on the outgoing MCP call.
 */
@Component
public class RequestIdFilter extends GenericFilterBean {

    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);
    private static final String MDC_KEY = "requestId";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String requestId = UUID.randomUUID().toString();
        MDC.put(MDC_KEY, requestId);
        if (response instanceof HttpServletResponse httpResponse) {
            httpResponse.setHeader("X-Request-Id", requestId);
        }
        long start = System.nanoTime();
        log.info("stage=request_received");
        try {
            chain.doFilter(request, response);
        } finally {
            log.info("stage=response_end elapsed_ms={}", (System.nanoTime() - start) / 1_000_000);
            MDC.remove(MDC_KEY);
        }
    }
}
