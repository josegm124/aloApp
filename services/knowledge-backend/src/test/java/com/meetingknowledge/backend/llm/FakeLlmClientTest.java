package com.meetingknowledge.backend.llm;

import com.meetingknowledge.backend.model.LlmRequest;
import com.meetingknowledge.backend.prompt.RealPromptBuilder;
import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.backend.model.RetrievedContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression test: FakeLlmClient's chunk count must track RealPromptBuilder's actual output.
 * This silently broke once already when F06 swapped StubPromptBuilder's "CHUNKS: N" debug line
 * for RealPromptBuilder's real format - caught by QuestionControllerLiveIntegrationTest, not by
 * a unit test, which is why this one now exists.
 */
class FakeLlmClientTest {

    private final FakeLlmClient fakeLlmClient = new FakeLlmClient();
    private final RealPromptBuilder promptBuilder = new RealPromptBuilder();

    @Test
    void reportsZeroChunksWhenContextIsEmpty() {
        String user = promptBuilder.buildUser("question", new RetrievedContext(List.of()));

        assertThat(fakeLlmClient.generate(new LlmRequest(promptBuilder.buildSystem(), user)).text())
                .isEqualTo("Context received: 0 chunks");
    }

    @Test
    void reportsTheRealChunkCountFromARealPromptBuilderPrompt() {
        RetrievedContext context = new RetrievedContext(List.of(
                new KnowledgeChunk("a::1", "text a", 0.9, "proveedor", "a.pdf", Map.of()),
                new KnowledgeChunk("b::2", "text b", 0.9, "proveedor", "b.pdf", Map.of()),
                new KnowledgeChunk("c::3", "text c", 0.9, "proveedor", "c.pdf", Map.of())));
        String user = promptBuilder.buildUser("question", context);

        assertThat(fakeLlmClient.generate(new LlmRequest(promptBuilder.buildSystem(), user)).text())
                .isEqualTo("Context received: 3 chunks");
    }
}
