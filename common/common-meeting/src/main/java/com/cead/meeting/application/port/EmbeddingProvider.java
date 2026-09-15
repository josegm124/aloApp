package com.cead.meeting.application.port;

/**
 * Text -> vector, reproducing docs/knowledge/current-rag-discovery.md's verified mechanism
 * (intfloat/multilingual-e5-base via embedding-service) exactly - two modes because the model's
 * own convention prefixes query text differently from passage/indexing text ("query: " vs
 * "passage: "), not because this is two different providers.
 */
public interface EmbeddingProvider {

    float[] embedQuery(String question);

    float[] embedPassage(String chunkText);
}
