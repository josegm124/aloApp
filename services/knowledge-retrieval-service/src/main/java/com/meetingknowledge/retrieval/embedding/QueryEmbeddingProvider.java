package com.meetingknowledge.retrieval.embedding;

/**
 * Converts a question into the same 768-dim vector space used to index finkok-manual.
 * See docs/current-rag-discovery.md for the exact mechanism this must reproduce.
 */
public interface QueryEmbeddingProvider {
    float[] embed(String question);
}
