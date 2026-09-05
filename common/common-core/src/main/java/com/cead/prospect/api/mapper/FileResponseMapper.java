package com.cead.prospect.api.mapper;

import com.cead.prospect.api.dto.common.FileExportResponse;
import com.cead.prospect.application.port.ExportFormat;
import com.cead.prospect.domain.export.ExportedFile;
import org.springframework.stereotype.Component;

/**
 * Converts an {@link ExportedFile} into the public {@link FileExportResponse} shape.
 *
 * <p>Every endpoint that writes a file — Mailchimp exports, Lusha exports, the contacts-from-file
 * import — reports it back the same way, so this lives in {@code common-core} rather than being
 * owned by (and depended on across) any one provider's API mapper.
 */
@Component
public class FileResponseMapper {

    public FileExportResponse toFileResponse(ExportedFile file) {
        return new FileExportResponse(
                file.fileName(),
                file.absolutePath(),
                ExportFormat.XLSX.name(),
                file.records(),
                file.sizeBytes());
    }
}
