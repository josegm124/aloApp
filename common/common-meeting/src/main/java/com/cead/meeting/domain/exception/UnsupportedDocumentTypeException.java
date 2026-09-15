package com.cead.meeting.domain.exception;

/** File extension isn't one V1 supports (txt/md/docx/pdf). */
public class UnsupportedDocumentTypeException extends RuntimeException {
    public UnsupportedDocumentTypeException(String filename) {
        super("Unsupported document type: " + filename + ". Supported: .txt, .md, .docx, .pdf");
    }
}
