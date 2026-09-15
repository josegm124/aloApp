package com.cead.meeting.infrastructure.extract;

import com.cead.meeting.application.port.TextExtractor;
import com.cead.meeting.domain.exception.TextExtractionException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/** .txt and .md - both already plain text, no parsing needed beyond decoding UTF-8. */
public class PlainTextExtractor implements TextExtractor {

    private static final Set<String> EXTENSIONS = Set.of("txt", "md");

    @Override
    public boolean supports(String extension) {
        return EXTENSIONS.contains(extension);
    }

    @Override
    public String extract(byte[] fileBytes, String filename) {
        try {
            return new String(fileBytes, StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            throw new TextExtractionException("Could not decode " + filename + " as UTF-8 text.", e);
        }
    }
}
