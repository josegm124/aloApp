package com.cead.meeting.application.query;

import com.cead.meeting.application.port.EmbeddingProvider;
import com.cead.meeting.application.port.MeetingLlmClient;
import com.cead.meeting.application.port.VectorIndexRepository;
import com.cead.meeting.domain.chunk.ScoredChunk;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * embed question -&gt; mandatory-tenant-filtered vector search -&gt; top-K chunks -&gt; RAG
 * prompt -&gt; LLM (§11). Never sends whole documents to the model, only the retrieved chunks -
 * this stays retrieval-augmented generation, not a document dump into the prompt.
 *
 * <p>Metering (usage reserve/commit/release) is the caller's responsibility (the Lambda handler,
 * matching F005's pattern) - this use case is called only after a reservation already exists, and
 * a caller must release it if this throws before returning.
 */
public class AskMeetingQuestionUseCase {

    private static final Logger log = LoggerFactory.getLogger(AskMeetingQuestionUseCase.class);
    private static final int TOP_K = 5;

    private final EmbeddingProvider embeddingProvider;
    private final VectorIndexRepository vectorIndex;
    private final MeetingPromptBuilder promptBuilder;
    private final MeetingLlmClient llmClient;

    public AskMeetingQuestionUseCase(
            EmbeddingProvider embeddingProvider,
            VectorIndexRepository vectorIndex,
            MeetingPromptBuilder promptBuilder,
            MeetingLlmClient llmClient) {
        this.embeddingProvider = embeddingProvider;
        this.vectorIndex = vectorIndex;
        this.promptBuilder = promptBuilder;
        this.llmClient = llmClient;
    }

    public AskMeetingQuestionResult execute(String userId, String question) {
        if (userId == null || userId.isBlank()) {
            // Never search without a known tenant - see VectorIndexRepository's own guard too;
            // both exist because this is the one place §8's gate could otherwise be silently
            // bypassed by a caller passing an empty string instead of omitting userId entirely.
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question must not be blank");
        }

        long start = System.nanoTime();
        float[] queryVector = embeddingProvider.embedQuery(question);
        // userId comes only from the authenticated caller (the Lambda handler's Authorizer
        // context) - never from this method's own caller-suppliable question text, and this is
        // the one and only place a search happens, so §8's gate is enforced here structurally.
        List<ScoredChunk> chunks = vectorIndex.search(userId, queryVector, TOP_K);
        log.info(
                "stage=retrieval_end elapsed_ms={} chunkCount={}",
                (System.nanoTime() - start) / 1_000_000,
                chunks.size());

        MeetingLlmClient.MeetingLlmRequest request =
                new MeetingLlmClient.MeetingLlmRequest(promptBuilder.buildSystem(), promptBuilder.buildUser(question, chunks));
        MeetingLlmClient.MeetingLlmResponse response = llmClient.answer(request);
        log.info(
                "stage=llm_end model={} inputTokens={} outputTokens={}",
                response.model(),
                response.inputTokens(),
                response.outputTokens());

        return new AskMeetingQuestionResult(response.text(), chunks, response.model(), response.inputTokens(), response.outputTokens());
    }
}
