package com.meetingknowledge.backend.model;

/**
 * Input to an LlmClient, provider-agnostic. Split system/user (rather than one combined string)
 * so providers can route systemPrompt through their dedicated system-message mechanism - which
 * for Anthropic also makes it a stable prompt-cache prefix, since it's identical across every
 * request while userMessage (the retrieved context) varies per question.
 */
public record LlmRequest(String systemPrompt, String userMessage) {
}
