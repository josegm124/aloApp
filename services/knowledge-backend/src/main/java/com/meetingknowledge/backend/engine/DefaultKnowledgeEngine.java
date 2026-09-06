package com.meetingknowledge.backend.engine;

import com.meetingknowledge.backend.model.AnswerResponse;
import com.meetingknowledge.backend.model.LlmRequest;
import com.meetingknowledge.backend.model.RetrievedContext;
import org.springframework.stereotype.Component;

@Component
public class DefaultKnowledgeEngine implements KnowledgeEngine, StreamingKnowledgeEngine {

    private final KnowledgeRetriever retriever;
    private final PromptBuilder promptBuilder;
    private final LlmClient llmClient;

    public DefaultKnowledgeEngine(KnowledgeRetriever retriever, PromptBuilder promptBuilder, LlmClient llmClient) {
        this.retriever = retriever;
        this.promptBuilder = promptBuilder;
        this.llmClient = llmClient;
    }

    @Override
    public AnswerResponse answer(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question must not be blank");
        }

        RetrievedContext context = retriever.retrieve(question);
        LlmRequest request = new LlmRequest(promptBuilder.buildSystem(), promptBuilder.buildUser(question, context));
        String text = llmClient.generate(request).text();
        return new AnswerResponse(text);
    }

    /**
     * codex plan section 8: if the configured LlmClient doesn't support streaming, fall back to
     * a full non-streaming answer delivered as a single delta - no separate engine, same
     * retrieval/prompt path either way.
     */
    @Override
    public void answerStream(String question, AnswerStreamListener listener) {
        if (question == null || question.isBlank()) {
            listener.onError(new IllegalArgumentException("question must not be blank"));
            return;
        }

        try {
            RetrievedContext context = retriever.retrieve(question);
            LlmRequest request = new LlmRequest(promptBuilder.buildSystem(), promptBuilder.buildUser(question, context));

            if (llmClient instanceof StreamingLlmClient streamingLlmClient) {
                streamingLlmClient.generateStream(request, listener);
            } else {
                listener.onDelta(llmClient.generate(request).text());
                listener.onComplete();
            }
        } catch (RuntimeException e) {
            listener.onError(e);
        }
    }
}
