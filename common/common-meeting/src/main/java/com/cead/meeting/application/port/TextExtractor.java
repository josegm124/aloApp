package com.cead.meeting.application.port;

/**
 * Turns an uploaded file's raw bytes into plain text. Implementations are chosen by file
 * extension (see {@code CompositeTextExtractor}); V1 supports txt/md (trivial) and docx/pdf
 * (§2 - PDF is the one that may be deferred to a second iteration if it doesn't fit cleanly, per
 * explicit instruction not to block the rest of the architecture on it).
 */
public interface TextExtractor {

    /** @return true if this extractor handles the given (lowercased) file extension, e.g. "pdf". */
    boolean supports(String extension);

    /** @throws com.cead.meeting.domain.exception.TextExtractionException if the bytes can't be parsed */
    String extract(byte[] fileBytes, String filename);
}
