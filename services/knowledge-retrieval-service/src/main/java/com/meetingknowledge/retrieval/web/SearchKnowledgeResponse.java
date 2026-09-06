package com.meetingknowledge.retrieval.web;

import com.meetingknowledge.common.model.KnowledgeChunk;

import java.util.List;

/** search_knowledge tool output (codex plan section 9). */
public record SearchKnowledgeResponse(List<KnowledgeChunk> chunks) {
}
