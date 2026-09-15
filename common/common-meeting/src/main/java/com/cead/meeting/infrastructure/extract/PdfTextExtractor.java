package com.cead.meeting.infrastructure.extract;

import com.cead.meeting.application.port.TextExtractor;
import com.cead.meeting.domain.exception.TextExtractionException;
import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/** .pdf via Apache PDFBox - second-iteration priority per §2, included since it fit cleanly without blocking the rest of the architecture. */
public class PdfTextExtractor implements TextExtractor {

    @Override
    public boolean supports(String extension) {
        return "pdf".equals(extension);
    }

    @Override
    public String extract(byte[] fileBytes, String filename) {
        try (PDDocument document = Loader.loadPDF(fileBytes)) {
            return new PDFTextStripper().getText(document);
        } catch (IOException | RuntimeException e) {
            throw new TextExtractionException("Could not parse " + filename + " as a .pdf file.", e);
        }
    }
}
