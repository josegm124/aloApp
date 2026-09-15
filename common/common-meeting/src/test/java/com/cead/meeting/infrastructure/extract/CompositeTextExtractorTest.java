package com.cead.meeting.infrastructure.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.meeting.domain.exception.TextExtractionException;
import com.cead.meeting.domain.exception.UnsupportedDocumentTypeException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

class CompositeTextExtractorTest {

    private final CompositeTextExtractor extractor = CompositeTextExtractor.withDefaults();

    @Test
    void extractsPlainTextFromTxt() {
        String result = extractor.extract("hello world".getBytes(StandardCharsets.UTF_8), "notes.txt");
        assertThat(result).isEqualTo("hello world");
    }

    @Test
    void extractsPlainTextFromMd() {
        String result = extractor.extract("# heading\ncontent".getBytes(StandardCharsets.UTF_8), "notes.md");
        assertThat(result).contains("heading").contains("content");
    }

    @Test
    void extractsTextFromARealDocxFile() throws Exception {
        byte[] docxBytes = buildRealDocx("This came from a real docx paragraph.");
        String result = extractor.extract(docxBytes, "transcript.docx");
        assertThat(result).contains("This came from a real docx paragraph.");
    }

    @Test
    void unsupportedExtensionIsRejected() {
        assertThatThrownBy(() -> extractor.extract("data".getBytes(StandardCharsets.UTF_8), "file.xlsx"))
                .isInstanceOf(UnsupportedDocumentTypeException.class);
    }

    @Test
    void corruptDocxBytesAreReportedAsExtractionFailureNotACrash() {
        assertThatThrownBy(() -> extractor.extract("not a real docx file".getBytes(StandardCharsets.UTF_8), "broken.docx"))
                .isInstanceOf(TextExtractionException.class);
    }

    @Test
    void corruptPdfBytesAreReportedAsExtractionFailureNotACrash() {
        assertThatThrownBy(() -> extractor.extract("not a real pdf file".getBytes(StandardCharsets.UTF_8), "broken.pdf"))
                .isInstanceOf(TextExtractionException.class);
    }

    private static byte[] buildRealDocx(String paragraphText) throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFParagraph paragraph = document.createParagraph();
            XWPFRun run = paragraph.createRun();
            run.setText(paragraphText);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            return out.toByteArray();
        }
    }
}
