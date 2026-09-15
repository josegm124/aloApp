package com.cead.meeting.application.port;

import com.cead.meeting.domain.chunk.IndexedChunk;
import com.cead.meeting.domain.chunk.ScoredChunk;
import java.util.List;

/**
 * The knowledge/RAG side (§7 - OpenSearch, never mixed with the DynamoDB control plane). Every
 * method takes an explicit, already-authenticated {@code userId} and must apply it as a mandatory
 * filter - §8's gate: it must be structurally impossible for one tenant's query to return
 * another's chunks, regardless of what a caller claims.
 */
public interface VectorIndexRepository {

    void index(List<IndexedChunk> chunks);

    List<ScoredChunk> search(String userId, float[] queryVector, int topK);

    void deleteByDocument(String userId, String documentId);
}
