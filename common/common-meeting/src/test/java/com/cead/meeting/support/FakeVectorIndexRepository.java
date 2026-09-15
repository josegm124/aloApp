package com.cead.meeting.support;

import com.cead.meeting.application.port.VectorIndexRepository;
import com.cead.meeting.domain.chunk.IndexedChunk;
import com.cead.meeting.domain.chunk.ScoredChunk;
import java.util.ArrayList;
import java.util.List;

/** Real tenant filtering (not a stub that ignores userId) - the same property the real OpenSearch repository must have, so use-case-level tests genuinely exercise §8's gate. */
public class FakeVectorIndexRepository implements VectorIndexRepository {

    private final List<IndexedChunk> indexed = new ArrayList<>();
    public String lastSearchUserId;
    public int searchCallCount;

    @Override
    public void index(List<IndexedChunk> chunks) {
        indexed.addAll(chunks);
    }

    @Override
    public List<ScoredChunk> search(String userId, float[] queryVector, int topK) {
        searchCallCount++;
        lastSearchUserId = userId;
        List<ScoredChunk> results = new ArrayList<>();
        for (IndexedChunk chunk : indexed) {
            if (chunk.userId().equals(userId)) {
                results.add(new ScoredChunk(chunk.chunkId(), chunk.documentId(), chunk.text(), chunk.sourceFilename(), 1.0));
            }
        }
        return results.stream().limit(topK).toList();
    }

    @Override
    public void deleteByDocument(String userId, String documentId) {
        indexed.removeIf(c -> c.userId().equals(userId) && c.documentId().equals(documentId));
    }

    public List<IndexedChunk> allIndexed() {
        return List.copyOf(indexed);
    }
}
