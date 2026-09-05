package com.cead.prospect.domain.export;

import java.nio.file.Path;

/**
 * The result of writing an {@link ExportDocument} to disk.
 *
 * <p>This — not the dataset — is what an API response carries. A campaign export can hold tens of
 * thousands of rows; returning them over HTTP would be useless to an LLM client and would blow up
 * its context. The caller gets the path and the counts, and reads the file if it needs the data.
 */
public record ExportedFile(String fileName, Path filePath, int records, long sizeBytes) {

    public String absolutePath() {
        return filePath.toAbsolutePath().toString();
    }
}
