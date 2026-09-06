package com.meetingknowledge.backend.engine;

/** codex plan section 11/31 (F09). */
public interface StreamingKnowledgeEngine {
    void answerStream(String question, AnswerStreamListener listener);
}
