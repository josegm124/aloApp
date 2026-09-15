package com.cead.meeting.infrastructure.extract;

import com.cead.meeting.application.port.TextExtractor;
import com.cead.meeting.domain.exception.UnsupportedDocumentTypeException;
import java.util.List;
import java.util.Locale;

/** Dispatches to the right extractor by file extension - the only class ingestion code depends on directly. */
public class CompositeTextExtractor implements TextExtractor {

    private final List<TextExtractor> extractors;

    public CompositeTextExtractor(List<TextExtractor> extractors) {
        this.extractors = List.copyOf(extractors);
    }

    public static CompositeTextExtractor withDefaults() {
        return new CompositeTextExtractor(List.of(new PlainTextExtractor(), new DocxTextExtractor(), new PdfTextExtractor()));
    }

    @Override
    public boolean supports(String extension) {
        return extractors.stream().anyMatch(e -> e.supports(extension));
    }

    @Override
    public String extract(byte[] fileBytes, String filename) {
        String extension = extensionOf(filename);
        return extractors.stream()
                .filter(e -> e.supports(extension))
                .findFirst()
                .orElseThrow(() -> new UnsupportedDocumentTypeException(filename))
                .extract(fileBytes, filename);
    }

    private static String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
