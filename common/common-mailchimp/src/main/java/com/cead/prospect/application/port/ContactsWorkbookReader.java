package com.cead.prospect.application.port;

import com.cead.prospect.domain.model.lusha.Prospect;
import java.util.List;

/**
 * Reads prospects back out of a {@code .xlsx} file previously written by a Lusha export
 * ({@code POST /api/v1/lusha/prospects/export}), the mirror image of {@link ExportService} on the
 * write side.
 *
 * <p>This is what lets a file downloaded in one run be loaded into Mailchimp in a later, separate
 * run — Claude Desktop (or any MCP client) already has the file on disk from the export step; this
 * port turns it back into the same {@link Prospect} records that produced it.
 */
public interface ContactsWorkbookReader {

    /**
     * @param xlsxContent the raw bytes of a {@code .xlsx} file
     * @throws com.cead.prospect.exception.ValidationException if the file is not a readable
     *     workbook, or has no "Prospects" sheet in the expected shape
     */
    List<Prospect> read(byte[] xlsxContent);
}
