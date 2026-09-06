package com.meetingknowledge.backend.model;

/** Web to Backend request body. Exactly one question per request (no batching). */
public record QuestionRequest(String question) {
}
