package com.meetingknowledge.backend.llm;

import com.meetingknowledge.backend.engine.AnswerStreamListener;
import com.meetingknowledge.backend.engine.LlmClient;
import com.meetingknowledge.backend.engine.StreamingLlmClient;
import com.meetingknowledge.backend.model.LlmRequest;
import com.meetingknowledge.backend.model.LlmResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic stand-in used to prove orchestration end-to-end before a real provider adapter
 * exists (codex plan section 27 / Phase 5). Selected via LLM_PROVIDER (default "fake") - the
 * conditional bean registration below IS the "LlmClientFactory" the plan describes (codex plan
 * section 16): exactly one LlmClient bean exists at a time, chosen by config, so
 * DefaultKnowledgeEngine's single-LlmClient constructor injection needs no factory class.
 *
 * Counts RealPromptBuilder's "[N]" chunk markers rather than requiring a dedicated debug line in
 * the prompt - this broke silently once (F06 swapped in the real prompt format, which dropped the
 * old "CHUNKS: N" line this used to look for), so it's covered by FakeLlmClientTest.
 */
@Component
@ConditionalOnProperty(name = "mka.llm.provider", havingValue = "fake", matchIfMissing = true)
public class FakeLlmClient implements LlmClient, StreamingLlmClient {

    private static final Pattern CHUNK_MARKER = Pattern.compile("(?m)^\\[\\d+\\]");

    @Override
    public LlmResponse generate(LlmRequest request) {
        return new LlmResponse(deterministicAnswer(request));
    }

    /** Streams the same deterministic answer word-by-word so the SSE pipe is testable without a real provider. */
    @Override
    public void generateStream(LlmRequest request, AnswerStreamListener listener) {
        try {
            for (String word : deterministicAnswer(request).split(" ")) {
                listener.onDelta(word + " ");
            }
            listener.onComplete();
        } catch (RuntimeException e) {
            listener.onError(e);
        }
    }

    private String deterministicAnswer(LlmRequest request) {
        Matcher matcher = CHUNK_MARKER.matcher(request.userMessage());
        int chunkCount = 0;
        while (matcher.find()) {
            chunkCount++;
        }
        return "Context received: " + chunkCount + " chunks";
    }
}
