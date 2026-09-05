package com.cead.prospect.infrastructure.export;

import com.cead.prospect.application.port.ExportFormat;
import com.cead.prospect.application.port.ExportService;
import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.domain.export.ExportDocument;
import com.cead.prospect.domain.export.ExportSheet;
import com.cead.prospect.domain.export.ExportedFile;
import com.cead.prospect.exception.FileExportException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Writes an {@link ExportDocument} as an .xlsx workbook.
 *
 * <p>The only class in the application that knows Apache POI exists. It knows nothing about
 * campaigns or prospects — it renders headers, rows and cell values — which is what allows a new
 * dataset to be exported without touching this file.
 *
 * <p>Large exports switch to {@link SXSSFWorkbook}, which flushes rows to a temporary file instead
 * of holding the whole workbook in memory. A full year of recipient activity can be hundreds of
 * thousands of rows; the non-streaming writer would exhaust the heap.
 */
@Service
public class ExcelExportService implements ExportService {

    private static final Logger log = LoggerFactory.getLogger(ExcelExportService.class);

    /** Rows kept in memory before SXSSF flushes them to disk. */
    private static final int SXSSF_WINDOW = 200;

    /** Excel's hard limit; a sheet cannot hold more. */
    private static final int EXCEL_MAX_ROWS = 1_048_575;

    private final ExportPathResolver pathResolver;
    private final ExportFileNameGenerator fileNameGenerator;
    private final ExportProperties properties;

    public ExcelExportService(
            ExportPathResolver pathResolver,
            ExportFileNameGenerator fileNameGenerator,
            ExportProperties properties) {
        this.pathResolver = pathResolver;
        this.fileNameGenerator = fileNameGenerator;
        this.properties = properties;
    }

    @Override
    public ExportFormat format() {
        return ExportFormat.XLSX;
    }

    @Override
    public ExportedFile export(ExportDocument document) {
        Path directory = pathResolver.directoryFor(document.subdirectory(), document.pathSegments());
        Path target =
                fileNameGenerator.resolveAvailablePath(
                        directory, document.baseName(), format().extension());

        boolean streaming = document.totalRows() >= properties.streamingRowThreshold();
        Workbook workbook = streaming ? new SXSSFWorkbook(SXSSF_WINDOW) : new XSSFWorkbook();

        try {
            Styles styles = new Styles(workbook);

            for (ExportSheet<?> sheet : document.sheets()) {
                writeSheet(workbook, sheet, styles);
            }
            if (!document.metadata().isEmpty()) {
                writeMetadataSheet(workbook, document.metadata(), styles);
            }

            try (OutputStream out = Files.newOutputStream(target)) {
                workbook.write(out);
            }

            long size = Files.size(target);
            log.debug(
                    "workbook written path={} sheets={} rows={} streaming={}",
                    target,
                    document.sheets().size(),
                    document.totalRows(),
                    streaming);

            return new ExportedFile(
                    target.getFileName().toString(), target, document.primaryRowCount(), size);

        } catch (IOException e) {
            throw new FileExportException(
                    "Could not write the .xlsx file to " + directory + ".",
                    "IOException writing " + target,
                    e);
        } finally {
            closeQuietly(workbook, streaming);
        }
    }

    private <T> void writeSheet(Workbook workbook, ExportSheet<T> sheet, Styles styles) {
        Sheet target = workbook.createSheet(safeSheetName(workbook, sheet.name()));

        Row header = target.createRow(0);
        List<String> headers = sheet.headers();
        for (int col = 0; col < headers.size(); col++) {
            Cell cell = header.createCell(col);
            cell.setCellValue(headers.get(col));
            cell.setCellStyle(styles.header());
        }

        int limit = Math.min(sheet.rowCount(), EXCEL_MAX_ROWS);
        if (limit < sheet.rowCount()) {
            log.warn(
                    "sheet truncated name={} requested={} written={} reason=excel-row-limit",
                    sheet.name(),
                    sheet.rowCount(),
                    limit);
        }

        for (int i = 0; i < limit; i++) {
            Row row = target.createRow(i + 1);
            List<Object> cells = sheet.cellsAt(i);
            for (int col = 0; col < cells.size(); col++) {
                writeCell(row.createCell(col), cells.get(col), styles);
            }
        }

        // Auto-sizing walks every row, which defeats the point of streaming; only size the
        // header on large sheets.
        if (!(workbook instanceof SXSSFWorkbook) && limit <= 5_000) {
            for (int col = 0; col < headers.size(); col++) {
                target.autoSizeColumn(col);
            }
        }
        target.createFreezePane(0, 1);
    }

    /**
     * A key/value sheet recording how the file was produced: executionId, filters, deduplication
     * strategy. With no database, this is what makes a spreadsheet found months later
     * self-explanatory — and it is why {@code ExportDocument.metadata} must never carry a secret.
     */
    private void writeMetadataSheet(Workbook workbook, Map<String, String> metadata, Styles styles) {
        Sheet sheet = workbook.createSheet(safeSheetName(workbook, "Execution"));
        Row header = sheet.createRow(0);
        Cell keyHeader = header.createCell(0);
        keyHeader.setCellValue("Property");
        keyHeader.setCellStyle(styles.header());
        Cell valueHeader = header.createCell(1);
        valueHeader.setCellValue("Value");
        valueHeader.setCellStyle(styles.header());

        int rowIndex = 1;
        for (Map.Entry<String, String> entry : metadata.entrySet()) {
            Row row = sheet.createRow(rowIndex++);
            row.createCell(0).setCellValue(entry.getKey());
            row.createCell(1).setCellValue(entry.getValue());
        }
        if (!(workbook instanceof SXSSFWorkbook)) {
            sheet.autoSizeColumn(0);
            sheet.autoSizeColumn(1);
        }
    }

    /**
     * Renders one value with the right Excel type, so dates sort as dates and numbers aggregate as
     * numbers rather than arriving as text.
     */
    private void writeCell(Cell cell, Object value, Styles styles) {
        // instanceof patterns rather than a pattern switch: pattern matching for switch is still a
        // preview feature on Java 17, and this project must build on a stock JDK 17 with no
        // --enable-preview flag.
        if (value == null) {
            cell.setBlank();
        } else if (value instanceof String s) {
            cell.setCellValue(truncate(s));
        } else if (value instanceof Boolean b) {
            cell.setCellValue(b);
        } else if (value instanceof OffsetDateTime odt) {
            cell.setCellValue(Date.from(odt.toInstant()));
            cell.setCellStyle(styles.dateTime());
        } else if (value instanceof LocalDateTime ldt) {
            cell.setCellValue(Date.from(ldt.atZone(ZoneId.systemDefault()).toInstant()));
            cell.setCellStyle(styles.dateTime());
        } else if (value instanceof LocalDate ld) {
            cell.setCellValue(java.sql.Date.valueOf(ld));
            cell.setCellStyle(styles.date());
        } else if (value instanceof Number n) {
            cell.setCellValue(n.doubleValue());
        } else if (value instanceof Iterable<?> iterable) {
            cell.setCellValue(truncate(joinIterable(iterable)));
        } else {
            cell.setCellValue(truncate(String.valueOf(value)));
        }
    }

    private String joinIterable(Iterable<?> values) {
        StringBuilder sb = new StringBuilder();
        for (Object value : values) {
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append(value);
        }
        return sb.toString();
    }

    /** Excel rejects any cell longer than 32767 characters, which would abort the whole write. */
    private String truncate(String value) {
        return value.length() > 32_767 ? value.substring(0, 32_764) + "..." : value;
    }

    /** Sheet names have Excel-specific restrictions and must be unique within the workbook. */
    private String safeSheetName(Workbook workbook, String requested) {
        String safe = WorkbookUtil.createSafeSheetName(requested);
        String candidate = safe;
        int suffix = 2;
        while (workbook.getSheet(candidate) != null) {
            String tail = "_" + suffix++;
            candidate =
                    safe.length() + tail.length() > 31
                            ? safe.substring(0, 31 - tail.length()) + tail
                            : safe + tail;
        }
        return candidate;
    }

    private void closeQuietly(Workbook workbook, boolean streaming) {
        try {
            if (streaming && workbook instanceof SXSSFWorkbook sxssf) {
                // Removes the temp files SXSSF spilled rows into.
                sxssf.dispose();
            }
            workbook.close();
        } catch (IOException e) {
            log.warn("could not release workbook resources: {}", e.getMessage());
        }
    }

    /** Cell styles are workbook-scoped and expensive; created once per export, never per cell. */
    private static final class Styles {
        private final CellStyle header;
        private final CellStyle dateTime;
        private final CellStyle date;

        Styles(Workbook workbook) {
            CreationHelper helper = workbook.getCreationHelper();

            Font bold = workbook.createFont();
            bold.setBold(true);
            this.header = workbook.createCellStyle();
            this.header.setFont(bold);

            this.dateTime = workbook.createCellStyle();
            this.dateTime.setDataFormat(helper.createDataFormat().getFormat("yyyy-mm-dd hh:mm:ss"));

            this.date = workbook.createCellStyle();
            this.date.setDataFormat(helper.createDataFormat().getFormat("yyyy-mm-dd"));
        }

        CellStyle header() {
            return header;
        }

        CellStyle dateTime() {
            return dateTime;
        }

        CellStyle date() {
            return date;
        }
    }
}
