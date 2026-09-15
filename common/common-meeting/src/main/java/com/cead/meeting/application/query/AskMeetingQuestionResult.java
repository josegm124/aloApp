package com.cead.meeting.application.query;

import com.cead.meeting.domain.chunk.ScoredChunk;
import java.util.List;

public record AskMeetingQuestionResult(
        String answer, List<ScoredChunk> sources, String model, long inputTokens, long outputTokens) {
}
