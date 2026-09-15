package com.cead.meeting.lambda;

import com.cead.meeting.application.query.AskMeetingQuestionResult;
import com.cead.meeting.domain.chunk.ScoredChunk;
import java.util.List;

/** §16: model/token counts are non-sensitive cost-observability metadata - never the prompt/answer text stored anywhere durable beyond this one response. */
public record MeetingAskLambdaData(String answer, List<Source> sources, String model, long inputTokens, long outputTokens) {

    public record Source(String documentId, String sourceFilename, double score) {}

    public static MeetingAskLambdaData from(AskMeetingQuestionResult result) {
        List<Source> sources = result.sources().stream().map(MeetingAskLambdaData::toSource).toList();
        return new MeetingAskLambdaData(result.answer(), sources, result.model(), result.inputTokens(), result.outputTokens());
    }

    private static Source toSource(ScoredChunk chunk) {
        return new Source(chunk.documentId(), chunk.sourceFilename(), chunk.score());
    }
}
