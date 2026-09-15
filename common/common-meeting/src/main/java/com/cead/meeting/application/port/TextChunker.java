package com.cead.meeting.application.port;

import java.util.List;

/** Splits extracted text into overlapping chunks suitable for embedding + retrieval. */
public interface TextChunker {

    List<String> chunk(String text);
}
