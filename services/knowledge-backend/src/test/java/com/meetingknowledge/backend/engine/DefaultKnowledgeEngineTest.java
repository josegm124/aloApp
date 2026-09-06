package com.meetingknowledge.backend.engine;

import com.meetingknowledge.backend.model.AnswerResponse;
import com.meetingknowledge.backend.model.LlmRequest;
import com.meetingknowledge.backend.model.LlmResponse;
import com.meetingknowledge.backend.model.RetrievedContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultKnowledgeEngineTest {

    /** PromptBuilder has two methods, so it's no longer a lambda-able functional interface. */
    private static PromptBuilder promptBuilder(String system, BiFunction<String, RetrievedContext, String> userFn) {
        return new PromptBuilder() {
            @Override
            public String buildSystem() {
                return system;
            }

            @Override
            public String buildUser(String question, RetrievedContext context) {
                return userFn.apply(question, context);
            }
        };
    }

    @Test
    void answersUsingRetrievedContextAndPrompt() {
        KnowledgeRetriever retriever = question -> new RetrievedContext(List.of());
        PromptBuilder promptBuilder = promptBuilder("SYSTEM", (question, context) -> "PROMPT:" + question);
        LlmClient llmClient = request -> new LlmResponse("ANSWER for " + request.userMessage());

        KnowledgeEngine engine = new DefaultKnowledgeEngine(retriever, promptBuilder, llmClient);

        AnswerResponse response = engine.answer("What happened?");

        assertEquals("ANSWER for PROMPT:What happened?", response.answer());
    }

    @Test
    void rejectsBlankQuestion() {
        KnowledgeRetriever retriever = question -> new RetrievedContext(List.of());
        PromptBuilder promptBuilder = promptBuilder("", (question, context) -> "");
        LlmClient llmClient = request -> new LlmResponse("");

        KnowledgeEngine engine = new DefaultKnowledgeEngine(retriever, promptBuilder, llmClient);

        assertThrows(IllegalArgumentException.class, () -> engine.answer("   "));
    }

    /** codex plan section 8: when the LlmClient doesn't support streaming, deliver one full-text delta then complete. */
    @Test
    void answerStreamFallsBackToASingleDeltaWhenLlmClientIsNotStreaming() {
        KnowledgeRetriever retriever = question -> new RetrievedContext(List.of());
        PromptBuilder promptBuilder = promptBuilder("SYSTEM", (question, context) -> "PROMPT");
        LlmClient llmClient = request -> new LlmResponse("full answer");

        DefaultKnowledgeEngine engine = new DefaultKnowledgeEngine(retriever, promptBuilder, llmClient);

        List<String> deltas = new ArrayList<>();
        boolean[] completed = {false};
        engine.answerStream("question", new AnswerStreamListener() {
            @Override
            public void onDelta(String textDelta) {
                deltas.add(textDelta);
            }

            @Override
            public void onComplete() {
                completed[0] = true;
            }

            @Override
            public void onError(Throwable error) {
                throw new AssertionError("unexpected error", error);
            }
        });

        assertEquals(List.of("full answer"), deltas);
        assertTrue(completed[0]);
    }

    /** When the LlmClient does support streaming, DefaultKnowledgeEngine delegates to it directly. */
    @Test
    void answerStreamDelegatesToStreamingLlmClientWhenAvailable() {
        KnowledgeRetriever retriever = question -> new RetrievedContext(List.of());
        PromptBuilder promptBuilder = promptBuilder("SYSTEM", (question, context) -> "PROMPT");
        class StreamingFakeLlmClient implements LlmClient, StreamingLlmClient {
            @Override
            public LlmResponse generate(LlmRequest request) {
                throw new AssertionError("should not be called when streaming is available");
            }

            @Override
            public void generateStream(LlmRequest request, AnswerStreamListener listener) {
                listener.onDelta("chunk-1 ");
                listener.onDelta("chunk-2");
                listener.onComplete();
            }
        }

        DefaultKnowledgeEngine engine = new DefaultKnowledgeEngine(retriever, promptBuilder, new StreamingFakeLlmClient());

        List<String> deltas = new ArrayList<>();
        engine.answerStream("question", new AnswerStreamListener() {
            @Override
            public void onDelta(String textDelta) {
                deltas.add(textDelta);
            }

            @Override
            public void onComplete() {
            }

            @Override
            public void onError(Throwable error) {
                throw new AssertionError("unexpected error", error);
            }
        });

        assertEquals(List.of("chunk-1 ", "chunk-2"), deltas);
    }

    @Test
    void answerStreamReportsBlankQuestionAsErrorNotException() {
        KnowledgeRetriever retriever = question -> new RetrievedContext(List.of());
        PromptBuilder promptBuilder = promptBuilder("", (question, context) -> "");
        LlmClient llmClient = request -> new LlmResponse("");

        DefaultKnowledgeEngine engine = new DefaultKnowledgeEngine(retriever, promptBuilder, llmClient);

        boolean[] errored = {false};
        engine.answerStream("   ", new AnswerStreamListener() {
            @Override
            public void onDelta(String textDelta) {
                throw new AssertionError("should not receive a delta");
            }

            @Override
            public void onComplete() {
                throw new AssertionError("should not complete");
            }

            @Override
            public void onError(Throwable error) {
                errored[0] = true;
            }
        });

        assertTrue(errored[0]);
    }
}
