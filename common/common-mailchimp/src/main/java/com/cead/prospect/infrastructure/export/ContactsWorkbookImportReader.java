package com.cead.prospect.infrastructure.export;

import com.cead.prospect.application.port.ContactsWorkbookReader;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.exception.ValidationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/**
 * Reads the "Prospects" sheet of a Lusha export workbook back into {@link Prospect} records.
 *
 * <p>The only class in the application that reads a workbook with Apache POI, mirroring
 * {@link ExcelExportService} on the write side. Columns are matched by header text rather than
 * position, so this stays correct if {@code LushaExportDocumentFactory} ever reorders its columns;
 * an unrecognised extra column is simply ignored, and a recognised column that is absent from the
 * file just produces a null field rather than a failure.
 */
@Component
public class ContactsWorkbookImportReader implements ContactsWorkbookReader {

    private static final String SHEET_NAME = "Prospects";
    private static final String LIST_DELIMITER = " | ";

    @Override
    public List<Prospect> read(byte[] xlsxContent) {
        try (var in = new ByteArrayInputStream(xlsxContent);
                var workbook = new XSSFWorkbook(in)) {

            Sheet sheet = workbook.getSheet(SHEET_NAME);
            if (sheet == null) {
                throw new ValidationException(
                        ("This file has no '%s' sheet — is it a Lusha export written by"
                                        + " POST /api/v1/lusha/prospects/export?")
                                .formatted(SHEET_NAME),
                        "workbook has no sheet named " + SHEET_NAME);
            }

            Row header = sheet.getRow(0);
            if (header == null) {
                throw new ValidationException(
                        "The '%s' sheet has no header row.".formatted(SHEET_NAME),
                        "row 0 is missing in sheet " + SHEET_NAME);
            }

            DataFormatter formatter = new DataFormatter();
            Map<String, Integer> columns = new LinkedHashMap<>();
            for (var cell : header) {
                String text = formatter.formatCellValue(cell).strip();
                if (!text.isEmpty()) {
                    columns.put(text, cell.getColumnIndex());
                }
            }
            if (!columns.containsKey("Email")) {
                throw new ValidationException(
                        "The '%s' sheet has no 'Email' column — is this really a Lusha export file?"
                                .formatted(SHEET_NAME),
                        "header row missing 'Email' column");
            }

            List<Prospect> prospects = new ArrayList<>();
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                Prospect prospect = toProspect(row, columns, formatter);
                if (prospect != null) {
                    prospects.add(prospect);
                }
            }
            return prospects;

        } catch (ValidationException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // POI/xmlbeans throw several different exception types for "this is not a valid
            // OOXML zip" (EmptyFileException, NotOfficeXmlFileException, XmlException, ...) — all
            // of them become the same caller-facing ValidationException instead of a generic 500.
            throw new ValidationException(
                    "This file could not be read as an .xlsx workbook.",
                    e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private Prospect toProspect(Row row, Map<String, Integer> columns, DataFormatter formatter) {
        String email = string(row, columns, formatter, "Email");
        boolean rowHasAnyValue = false;
        for (int col : columns.values()) {
            if (row.getCell(col) != null && !formatter.formatCellValue(row.getCell(col)).isBlank()) {
                rowHasAnyValue = true;
                break;
            }
        }
        if (!rowHasAnyValue) {
            return null;
        }

        return new Prospect(
                string(row, columns, formatter, "Lusha Contact ID"),
                string(row, columns, formatter, "First Name"),
                string(row, columns, formatter, "Last Name"),
                string(row, columns, formatter, "Full Name"),
                string(row, columns, formatter, "Job Title"),
                list(row, columns, formatter, "Departments"),
                string(row, columns, formatter, "Seniority"),
                null, // companyId is not a written column; not needed to import into Mailchimp
                string(row, columns, formatter, "Company"),
                string(row, columns, formatter, "Company Domain"),
                string(row, columns, formatter, "Company Industry"),
                string(row, columns, formatter, "Country"),
                string(row, columns, formatter, "State"),
                string(row, columns, formatter, "City"),
                string(row, columns, formatter, "LinkedIn"),
                email,
                string(row, columns, formatter, "Email Type"),
                string(row, columns, formatter, "Email Confidence"),
                list(row, columns, formatter, "Additional Emails"),
                string(row, columns, formatter, "Phone"),
                string(row, columns, formatter, "Phone Type"),
                bool(row, columns, formatter, "Do Not Call"),
                list(row, columns, formatter, "Additional Phones"),
                bool(row, columns, formatter, "Revealed") == Boolean.TRUE,
                list(row, columns, formatter, "Available Data Points"),
                intOrZero(row, columns, formatter, "Estimated Reveal Credits"),
                string(row, columns, formatter, "Error Code"),
                string(row, columns, formatter, "Error Message"));
    }

    private String string(Row row, Map<String, Integer> columns, DataFormatter formatter, String header) {
        Integer col = columns.get(header);
        if (col == null) {
            return null;
        }
        var cell = row.getCell(col);
        if (cell == null) {
            return null;
        }
        String value = formatter.formatCellValue(cell).strip();
        return value.isEmpty() ? null : value;
    }

    private List<String> list(Row row, Map<String, Integer> columns, DataFormatter formatter, String header) {
        String raw = string(row, columns, formatter, header);
        if (raw == null) {
            return List.of();
        }
        return List.of(raw.split("\\s*\\" + LIST_DELIMITER.strip() + "\\s*")).stream()
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private Boolean bool(Row row, Map<String, Integer> columns, DataFormatter formatter, String header) {
        String raw = string(row, columns, formatter, header);
        if (raw == null) {
            return null;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "true", "yes", "1" -> Boolean.TRUE;
            case "false", "no", "0" -> Boolean.FALSE;
            default -> null;
        };
    }

    private int intOrZero(Row row, Map<String, Integer> columns, DataFormatter formatter, String header) {
        String raw = string(row, columns, formatter, header);
        if (raw == null) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
