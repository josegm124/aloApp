package com.cead.meeting.infrastructure.extract;

import com.cead.meeting.application.port.TextExtractor;
import com.cead.meeting.domain.exception.TextExtractionException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

/** .docx via Apache POI - already a project dependency (common-core, for Excel export/import). */
public class DocxTextExtractor implements TextExtractor {

    @Override
    public boolean supports(String extension) {
        return "docx".equals(extension);
    }

    @Override
    public String extract(byte[] fileBytes, String filename) {
        try (var in = new ByteArrayInputStream(fileBytes);
                XWPFDocument document = new XWPFDocument(in);
                XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            return extractor.getText();
        } catch (IOException | RuntimeException e) {
            throw new TextExtractionException("Could not parse " + filename + " as a .docx file.", e);
        }
    }
}
