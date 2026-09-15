package com.cead.meeting.support;

import com.cead.meeting.application.port.MeetingLlmClient;

public class FakeMeetingLlmClient implements MeetingLlmClient {

    public MeetingLlmRequest lastRequest;
    private String answer = "fake answer";

    public FakeMeetingLlmClient withAnswer(String answer) {
        this.answer = answer;
        return this;
    }

    @Override
    public MeetingLlmResponse answer(MeetingLlmRequest request) {
        this.lastRequest = request;
        return new MeetingLlmResponse(answer, "fake-model", 10, 5);
    }
}
