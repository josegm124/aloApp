package com.meetingknowledge.backend.model;

/** Output from an LlmClient: the generated answer text. */
public record LlmResponse(String text) {
}
