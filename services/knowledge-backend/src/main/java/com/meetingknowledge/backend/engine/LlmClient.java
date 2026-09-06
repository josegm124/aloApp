package com.meetingknowledge.backend.engine;

import com.meetingknowledge.backend.model.LlmRequest;
import com.meetingknowledge.backend.model.LlmResponse;

/** Abstraction over a generative LLM provider. Never referenced concretely outside its adapter. */
public interface LlmClient {
    LlmResponse generate(LlmRequest request);
}
