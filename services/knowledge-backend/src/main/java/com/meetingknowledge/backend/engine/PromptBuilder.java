package com.meetingknowledge.backend.engine;

import com.meetingknowledge.backend.model.RetrievedContext;

/**
 * Builds prompt content, provider-agnostic. Split system/user: buildSystem() is identical across
 * every request (a stable prompt-cache prefix), buildUser() carries the per-question retrieved
 * context.
 */
public interface PromptBuilder {
    String buildSystem();

    String buildUser(String question, RetrievedContext context);
}
