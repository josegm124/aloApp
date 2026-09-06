package com.meetingknowledge.backend.engine;

import com.meetingknowledge.backend.model.LlmRequest;

/**
 * codex plan section 2.7/16. Optional capability an LlmClient may additionally implement. Not
 * every provider adapter needs to - see StreamingKnowledgeEngine's fallback.
 */
public interface StreamingLlmClient {
    void generateStream(LlmRequest request, AnswerStreamListener listener);
}
