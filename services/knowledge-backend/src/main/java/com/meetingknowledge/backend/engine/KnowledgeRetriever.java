package com.meetingknowledge.backend.engine;

import com.meetingknowledge.backend.model.RetrievedContext;

/** Retrieves context for a question. The KnowledgeEngine never knows this goes through the MCP. */
public interface KnowledgeRetriever {
    RetrievedContext retrieve(String question);
}
