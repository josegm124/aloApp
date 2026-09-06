package com.meetingknowledge.backend.engine;

/** codex plan section 8: logical events are start (implicit), then delta calls, then complete - or an error instead. */
public interface AnswerStreamListener {
    void onDelta(String textDelta);

    void onComplete();

    void onError(Throwable error);
}
