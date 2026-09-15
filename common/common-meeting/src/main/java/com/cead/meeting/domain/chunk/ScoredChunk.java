package com.cead.meeting.domain.chunk;

/** One retrieval hit: chunk text plus enough provenance to cite it, never another tenant's data (§8/§11). */
public record ScoredChunk(String chunkId, String documentId, String text, String sourceFilename, double score) {
}
