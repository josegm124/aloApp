package com.cead.meeting.domain.exception;

/** The file's bytes could not be parsed into text (corrupt file, unreadable encoding, empty content). */
public class TextExtractionException extends RuntimeException {
    public TextExtractionException(String message) {
        super(message);
    }

    public TextExtractionException(String message, Throwable cause) {
        super(message, cause);
    }
}
