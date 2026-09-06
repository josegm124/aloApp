package com.meetingknowledge.backend.engine;

import com.meetingknowledge.backend.model.AnswerResponse;

/**
 * Orchestrates: validate question -> retrieve context -> build prompt -> call LlmClient -> answer.
 * Must never talk to OpenSearch, an LLM SDK, or UI concerns directly.
 */
public interface KnowledgeEngine {
    AnswerResponse answer(String question);
}
