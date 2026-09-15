package com.cead.meeting.infrastructure.llm;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.TextBlockParam;
import com.cead.meeting.application.port.MeetingLlmClient;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * §3: same library, same model, same prompt-caching approach as knowledge-backend's
 * AnthropicLlmClient (docs/knowledge/latency-report.md's real A/B evidence) - reimplemented here
 * rather than depended-on directly because services never depend on another service's classes in
 * this project (only common-* modules), and this lives in common-meeting for exactly that reason.
 * No streaming - see {@link MeetingLlmClient}'s javadoc.
 */
public class AnthropicMeetingLlmClient implements MeetingLlmClient {

    private static final Logger log = LoggerFactory.getLogger(AnthropicMeetingLlmClient.class);
    private static final String DEFAULT_MODEL = "claude-haiku-4-5";
    private static final long MAX_TOKENS = 2048L;

    private final AnthropicClient client;
    private final String model;

    public AnthropicMeetingLlmClient(String apiKey, String configuredModel) {
        this.client = AnthropicOkHttpClient.builder().apiKey(apiKey).build();
        this.model = configuredModel == null || configuredModel.isBlank() ? DEFAULT_MODEL : configuredModel;
        log.info("Meeting Anthropic model={}", model);
    }

    @Override
    public MeetingLlmResponse answer(MeetingLlmRequest request) {
        long start = System.nanoTime();
        log.info("stage=llm_start");
        try {
            Message response =
                    client.messages()
                            .create(
                                    MessageCreateParams.builder()
                                            .model(model)
                                            .maxTokens(MAX_TOKENS)
                                            .systemOfTextBlockParams(
                                                    List.of(
                                                            TextBlockParam.builder()
                                                                    .text(request.systemPrompt())
                                                                    .cacheControl(CacheControlEphemeral.builder().build())
                                                                    .build()))
                                            .addUserMessage(request.userMessage())
                                            .build());

            String text =
                    response.content().stream().flatMap(block -> block.text().stream()).map(block -> block.text()).collect(Collectors.joining());

            long inputTokens = response.usage().inputTokens();
            long outputTokens = response.usage().outputTokens();
            log.info(
                    "stage=llm_end elapsed_ms={} inputTokens={} outputTokens={}",
                    (System.nanoTime() - start) / 1_000_000,
                    inputTokens,
                    outputTokens);
            return new MeetingLlmResponse(text, model, inputTokens, outputTokens);
        } catch (RuntimeException e) {
            throw new MeetingLlmProviderException("Anthropic request failed", e);
        }
    }

    public static class MeetingLlmProviderException extends RuntimeException {
        public MeetingLlmProviderException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
