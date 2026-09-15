package com.cead.meeting.infrastructure.chunk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class SimpleTextChunkerTest {

    @Test
    void emptyTextProducesNoChunks() {
        assertThat(new SimpleTextChunker().chunk("")).isEmpty();
        assertThat(new SimpleTextChunker().chunk("   ")).isEmpty();
    }

    @Test
    void shortTextProducesExactlyOneChunk() {
        List<String> chunks = new SimpleTextChunker(220, 40).chunk("hello world this is a short document");
        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0)).isEqualTo("hello world this is a short document");
    }

    @Test
    void longTextIsSplitIntoMultipleOverlappingChunks() {
        String longText = wordsOf(500);
        List<String> chunks = new SimpleTextChunker(100, 20).chunk(longText);

        assertThat(chunks.size()).isGreaterThan(1);
        // every word in the source appears in at least one chunk - chunking never drops content
        String allChunksJoined = String.join(" ", chunks);
        for (String word : longText.split(" ")) {
            assertThat(allChunksJoined).contains(word);
        }
    }

    @Test
    void rejectsOverlapGreaterThanOrEqualToChunkSize() {
        assertThatThrownBy(() -> new SimpleTextChunker(50, 50)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SimpleTextChunker(50, 60)).isInstanceOf(IllegalArgumentException.class);
    }

    private static String wordsOf(int count) {
        return java.util.stream.IntStream.range(0, count).mapToObj(i -> "word" + i).collect(Collectors.joining(" "));
    }
}
