package com.cead.meeting.domain.chunk;

import java.time.Instant;

/** One chunk as written to / read from the tenant-isolated OpenSearch index. */
public record IndexedChunk(
        String chunkId,
        String userId,
        String documentId,
        int chunkIndex,
        String text,
        float[] embedding,
        String sourceFilename,
        Instant createdAt) {
}
