package com.cead.meeting.application.port;

/**
 * Provider-agnostic LLM port, deliberately behind this seam (§3) so a future
 * Claude Haiku 4.5 <-> GPT-5.6 Luna swap touches only the infrastructure adapter, never
 * {@code AskMeetingQuestionUseCase} or the prompt-building logic. No streaming variant - V1's Q&A
 * is request/response only (§13: no chat UI), unlike knowledge-backend's SSE-capable client.
 */
public interface MeetingLlmClient {

    MeetingLlmResponse answer(MeetingLlmRequest request);

    record MeetingLlmRequest(String systemPrompt, String userMessage) {}

    /**
     * @param inputTokens @param outputTokens non-sensitive cost-observability metadata (§16) - never the
     *     prompt/answer text itself in anything durable like an audit record.
     */
    record MeetingLlmResponse(String text, String model, long inputTokens, long outputTokens) {}
}
