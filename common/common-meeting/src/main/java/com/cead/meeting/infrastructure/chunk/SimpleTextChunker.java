package com.cead.meeting.infrastructure.chunk;

import com.cead.meeting.application.port.TextChunker;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Word-count windowed chunking with overlap - deliberately simple for V1 (no sentence-boundary
 * detection, no semantic chunking), matching e5-base's own indexing convention
 * (docs/knowledge/current-rag-discovery.md: whole passages, not hand-tuned splits). Overlap keeps
 * a sentence that straddles a chunk boundary retrievable from either side.
 */
public class SimpleTextChunker implements TextChunker {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private final int wordsPerChunk;
    private final int overlapWords;

    public SimpleTextChunker() {
        this(220, 40);
    }

    public SimpleTextChunker(int wordsPerChunk, int overlapWords) {
        if (wordsPerChunk <= overlapWords) {
            throw new IllegalArgumentException("wordsPerChunk must exceed overlapWords, or chunking never advances");
        }
        this.wordsPerChunk = wordsPerChunk;
        this.overlapWords = overlapWords;
    }

    @Override
    public List<String> chunk(String text) {
        String[] words = WHITESPACE.split(text.strip());
        if (words.length == 0 || (words.length == 1 && words[0].isEmpty())) {
            return List.of();
        }

        List<String> chunks = new ArrayList<>();
        int start = 0;
        int step = wordsPerChunk - overlapWords;
        while (start < words.length) {
            int end = Math.min(start + wordsPerChunk, words.length);
            chunks.add(String.join(" ", java.util.Arrays.asList(words).subList(start, end)));
            if (end == words.length) {
                break;
            }
            start += step;
        }
        return chunks;
    }
}
