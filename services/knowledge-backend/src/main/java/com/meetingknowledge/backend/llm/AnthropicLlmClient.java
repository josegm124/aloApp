package com.meetingknowledge.backend.llm;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.TextBlockParam;
import com.meetingknowledge.backend.engine.AnswerStreamListener;
import com.meetingknowledge.backend.engine.LlmClient;
import com.meetingknowledge.backend.engine.StreamingLlmClient;
import com.meetingknowledge.backend.model.LlmRequest;
import com.meetingknowledge.backend.model.LlmResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * codex plan section 16/29 (F07), streaming section 31 (F09). Selected via LLM_PROVIDER=anthropic
 * (see FakeLlmClient's Javadoc for how the conditional-bean selection works). Default model is
 * claude-haiku-4-5 - chosen after an explicit A/B comparison against claude-sonnet-5 on this
 * project's actual questions (docs/latency-report.md): Haiku was both faster (1.91s vs 2.63s avg
 * end-to-end) and cheaper ($1/$5 vs $2/$10 per MTok) for this task - retrieval-grounded
 * summarization from already-fetched chunks, not open-ended reasoning - with no observed quality
 * loss. Overridable via LLM_MODEL (e.g. claude-sonnet-5) if a future question set needs more
 * reasoning depth than plain extraction.
 *
 * System prompt goes through the API's dedicated system field (not concatenated into the user
 * turn, as an earlier version of this class did) with cache_control: it's byte-identical across
 * every request, so this is exactly the case Anthropic's prompt caching is for - the per-question
 * retrieved-context part still goes in the user message, uncached, since it differs every time.
 */
@Component
@ConditionalOnProperty(name = "mka.llm.provider", havingValue = "anthropic")
public class AnthropicLlmClient implements LlmClient, StreamingLlmClient {

    private static final Logger log = LoggerFactory.getLogger(AnthropicLlmClient.class);
    private static final String DEFAULT_MODEL = "claude-haiku-4-5";
    private static final long MAX_TOKENS = 2048L;

    private final AnthropicClient client;
    private final String model;

    public AnthropicLlmClient(
            @Value("${mka.llm.api-key}") String apiKey,
            @Value("${mka.llm.model:}") String configuredModel) {
        this.client = AnthropicOkHttpClient.builder().apiKey(apiKey).build();
        this.model = configuredModel.isBlank() ? DEFAULT_MODEL : configuredModel;
        log.info("Anthropic model={}", model);
    }

    @Override
    public LlmResponse generate(LlmRequest request) {
        long start = System.nanoTime();
        log.info("stage=llm_start");
        try {
            Message response = client.messages().create(buildParams(request));

            String text = response.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(block -> block.text())
                    .collect(Collectors.joining());

            log.info("stage=llm_end elapsed_ms={}", (System.nanoTime() - start) / 1_000_000);
            return new LlmResponse(text);
        } catch (RuntimeException e) {
            throw new LlmProviderException("Anthropic request failed", e);
        }
    }

    @Override
    public void generateStream(LlmRequest request, AnswerStreamListener listener) {
        long start = System.nanoTime();
        log.info("stage=llm_start");
        AtomicBoolean firstTokenLogged = new AtomicBoolean(false);
        try (StreamResponse<RawMessageStreamEvent> streamResponse = client.messages().createStreaming(buildParams(request))) {
            streamResponse.stream()
                    .flatMap(event -> event.contentBlockDelta().stream())
                    .flatMap(deltaEvent -> deltaEvent.delta().text().stream())
                    .forEach(textDelta -> {
                        if (firstTokenLogged.compareAndSet(false, true)) {
                            log.info("stage=llm_first_token elapsed_ms={}", (System.nanoTime() - start) / 1_000_000);
                        }
                        listener.onDelta(textDelta.text());
                    });
            log.info("stage=llm_end elapsed_ms={}", (System.nanoTime() - start) / 1_000_000);
            listener.onComplete();
        } catch (RuntimeException e) {
            listener.onError(new LlmProviderException("Anthropic streaming request failed", e));
        }
    }

    private MessageCreateParams buildParams(LlmRequest request) {
        return MessageCreateParams.builder()
                .model(model)
                .maxTokens(MAX_TOKENS)
                .systemOfTextBlockParams(List.of(
                        TextBlockParam.builder()
                                .text(request.systemPrompt())
                                .cacheControl(CacheControlEphemeral.builder().build())
                                .build()))
                .addUserMessage(request.userMessage())
                .build();
    }
}
