package com.cead.prospect.domain.export;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A complete export request: which sheets to write, where to put the file, and what to call it.
 *
 * <p>Format-neutral on purpose. {@code ExcelExportService} turns this into an .xlsx; a future
 * {@code CsvExportService} could turn the same object into a set of .csv files without any change
 * to the use cases that build it.
 */
public record ExportDocument(
        String baseName,
        ExportSubdirectory subdirectory,
        /** Extra directory levels under {@code subdirectory}, applied in order (e.g. a date, then an audience name). */
        List<String> pathSegments,
        List<ExportSheet<?>> sheets,
        Map<String, String> metadata) {

    public ExportDocument {
        if (baseName == null || baseName.isBlank()) {
            throw new IllegalArgumentException("baseName must not be blank");
        }
        pathSegments = pathSegments == null ? List.of() : List.copyOf(pathSegments);
        sheets = List.copyOf(sheets);
        // NOT Map.copyOf: that returns an unordered map, which would randomise the row order of the
        // audit sheet from one run to the next and make two exports impossible to diff. The builder
        // inserts these in a deliberate reading order, and that order is part of the output.
        metadata =
                java.util.Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    public static Builder builder(String baseName, ExportSubdirectory subdirectory) {
        return new Builder(baseName, subdirectory);
    }

    /** Rows across all sheets — the number reported back to the caller as {@code records}. */
    public int totalRows() {
        return sheets.stream().mapToInt(ExportSheet::rowCount).sum();
    }

    /** Rows of the first sheet, which is the primary dataset when a document has several sheets. */
    public int primaryRowCount() {
        return sheets.isEmpty() ? 0 : sheets.get(0).rowCount();
    }

    public static final class Builder {
        private final String baseName;
        private final ExportSubdirectory subdirectory;
        private List<String> pathSegments = List.of();
        private final List<ExportSheet<?>> sheets = new java.util.ArrayList<>();
        private final Map<String, String> metadata = new LinkedHashMap<>();

        private Builder(String baseName, ExportSubdirectory subdirectory) {
            this.baseName = baseName;
            this.subdirectory = subdirectory;
        }

        /** Nests the file under extra directory levels, e.g. {@code List.of("2026-08-20", "BD 2")}. */
        public Builder pathSegments(List<String> segments) {
            this.pathSegments = segments == null ? List.of() : List.copyOf(segments);
            return this;
        }

        public <T> Builder sheet(String name, List<ExportColumn<T>> columns, List<T> rows) {
            sheets.add(new ExportSheet<>(name, columns, rows));
            return this;
        }

        /**
         * Adds a key/value line to the "Execution" sheet. Use it for run metadata (executionId,
         * filters applied, deduplication strategy) — never for credentials.
         */
        public Builder metadata(String key, Object value) {
            if (value != null) {
                metadata.put(key, String.valueOf(value));
            }
            return this;
        }

        public ExportDocument build() {
            return new ExportDocument(baseName, subdirectory, pathSegments, sheets, metadata);
        }
    }
}
