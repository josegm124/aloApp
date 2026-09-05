package com.cead.prospect.application.port;

import com.cead.prospect.domain.export.ExportDocument;
import com.cead.prospect.domain.export.ExportedFile;

/**
 * Outbound port for turning a dataset into a file on disk.
 *
 * <p>Use cases depend on this interface only, so adding a new output format is a new implementation
 * plus a configuration switch — no change to any use case.
 */
public interface ExportService {

    /**
     * Writes the document and returns its on-disk metadata.
     *
     * @throws com.cead.prospect.exception.FileExportException if the file cannot be written
     */
    ExportedFile export(ExportDocument document);

    /** The format produced, e.g. {@code XLSX}. Used for file naming and for reporting. */
    ExportFormat format();
}
