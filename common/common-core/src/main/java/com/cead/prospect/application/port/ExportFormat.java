package com.cead.prospect.application.port;

/** Output formats the application can produce. XLSX is the only one implemented today. */
public enum ExportFormat {
    XLSX("xlsx");

    private final String extension;

    ExportFormat(String extension) {
        this.extension = extension;
    }

    public String extension() {
        return extension;
    }
}
