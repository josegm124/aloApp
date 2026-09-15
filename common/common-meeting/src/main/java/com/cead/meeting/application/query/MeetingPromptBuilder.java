package com.cead.meeting.application.query;

import com.cead.meeting.domain.chunk.ScoredChunk;
import java.util.List;

/** Provider-agnostic: only produces prompt text, never talks to an LLM SDK - mirrors knowledge-backend's PromptBuilder split. */
public interface MeetingPromptBuilder {

    String buildSystem();

    String buildUser(String question, List<ScoredChunk> chunks);
}
