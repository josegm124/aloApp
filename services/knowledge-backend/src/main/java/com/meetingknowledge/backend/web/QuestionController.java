package com.meetingknowledge.backend.web;

import com.meetingknowledge.backend.engine.AnswerStreamListener;
import com.meetingknowledge.backend.engine.KnowledgeEngine;
import com.meetingknowledge.backend.engine.StreamingKnowledgeEngine;
import com.meetingknowledge.backend.model.AnswerResponse;
import com.meetingknowledge.backend.model.QuestionRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

/** Web to Backend contract (codex plan section 7/8). No RAG logic lives here. */
@RestController
public class QuestionController {

    private static final Logger log = LoggerFactory.getLogger(QuestionController.class);
    private static final long STREAM_TIMEOUT_MS = 60_000L;

    private final KnowledgeEngine knowledgeEngine;
    private final StreamingKnowledgeEngine streamingKnowledgeEngine;

    public QuestionController(KnowledgeEngine knowledgeEngine, StreamingKnowledgeEngine streamingKnowledgeEngine) {
        this.knowledgeEngine = knowledgeEngine;
        this.streamingKnowledgeEngine = streamingKnowledgeEngine;
    }

    @PostMapping("/api/questions")
    public AnswerResponse ask(@RequestBody QuestionRequest request) {
        requireNonBlank(request);
        return knowledgeEngine.answer(request.question());
    }

    /**
     * codex plan section 8: start -> delta* -> done, or an error event instead of done.
     * MDC (and its requestId) is thread-local and doesn't cross into the background thread that
     * does the real work, so it's captured here and re-applied inside runStream - otherwise
     * McpKnowledgeRetriever/AnthropicLlmClient would each fall back to a fresh, uncorrelated id.
     * Same reason RequestIdFilter's own response_end doesn't measure true end-to-end time for
     * this endpoint (the controller method returns as soon as the emitter is created, long before
     * streaming finishes) - end_to_end is logged explicitly in onComplete/onError instead.
     */
    @PostMapping(value = "/api/questions/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter askStream(@RequestBody QuestionRequest request) {
        requireNonBlank(request);

        String requestId = MDC.get("requestId");
        long streamStart = System.nanoTime();
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        new Thread(() -> runStream(request.question(), emitter, requestId, streamStart), "answer-stream").start();
        return emitter;
    }

    private void runStream(String question, SseEmitter emitter, String requestId, long streamStart) {
        if (requestId != null) {
            MDC.put("requestId", requestId);
        }
        try {
            emitter.send(SseEmitter.event().name("start").data(""));
        } catch (IOException e) {
            emitter.completeWithError(e);
            MDC.remove("requestId");
            return;
        }

        streamingKnowledgeEngine.answerStream(question, new AnswerStreamListener() {
            @Override
            public void onDelta(String textDelta) {
                try {
                    emitter.send(SseEmitter.event().name("delta").data(textDelta));
                } catch (IOException e) {
                    emitter.completeWithError(e);
                }
            }

            @Override
            public void onComplete() {
                try {
                    emitter.send(SseEmitter.event().name("done").data(""));
                    emitter.complete();
                } catch (IOException e) {
                    emitter.completeWithError(e);
                } finally {
                    log.info("stage=end_to_end elapsed_ms={}", (System.nanoTime() - streamStart) / 1_000_000);
                    MDC.remove("requestId");
                }
            }

            @Override
            public void onError(Throwable error) {
                try {
                    emitter.send(SseEmitter.event().name("error").data(ErrorMessages.forError(error)));
                } catch (IOException ignored) {
                    // client already gone - fall through to complete the emitter below regardless
                }
                emitter.completeWithError(error);
                log.info("stage=end_to_end elapsed_ms={} (error)", (System.nanoTime() - streamStart) / 1_000_000);
                MDC.remove("requestId");
            }
        });
    }

    private void requireNonBlank(QuestionRequest request) {
        if (request.question() == null || request.question().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "question must not be blank");
        }
    }
}
