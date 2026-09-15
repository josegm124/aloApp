package com.cead.meeting.support;

import com.cead.meeting.application.port.EmbeddingProvider;

public class FakeEmbeddingProvider implements EmbeddingProvider {

    @Override
    public float[] embedQuery(String question) {
        return new float[] {1f, 0f, 0f};
    }

    @Override
    public float[] embedPassage(String chunkText) {
        return new float[] {1f, 0f, 0f};
    }
}
