package com.meetingknowledge.retrieval.web;

/** search_knowledge tool input (codex plan section 9). One call = one question. */
public record SearchKnowledgeRequest(String question) {
}
