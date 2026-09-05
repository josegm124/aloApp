package com.cead.prospect.infrastructure.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.domain.export.ExportColumn;
import com.cead.prospect.domain.export.ExportDocument;
import com.cead.prospect.domain.export.ExportSubdirectory;
import com.cead.prospect.domain.export.ExportedFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What actually lands in the .xlsx file. */
class ExcelExportServiceTest {

    @TempDir Path exportRoot;

    private record Row(String name, Integer count, Double rate, OffsetDateTime when, Boolean flag,
            List<String> urls) {}

    private static final List<ExportColumn<Row>> COLUMNS =
            List.of(
                    ExportColumn.of("Name", Row::name),
                    ExportColumn.of("Count", Row::count),
                    ExportColumn.of("Rate", Row::rate),
                    ExportColumn.of("When", Row::when),
                    ExportColumn.of("Flag", Row::flag),
                    ExportColumn.of("URLs", Row::urls));

    private ExcelExportService serviceWithThreshold(int streamingThreshold) {
        ExportProperties properties = new ExportProperties(exportRoot.toString(), streamingThreshold);
        return new ExcelExportService(
                new ExportPathResolver(properties),
                new ExportFileNameGenerator(
                        Clock.fixed(Instant.parse("2026-08-19T10:00:00Z"), ZoneOffset.UTC)),
                properties);
    }

    @Test
    @DisplayName("numbers, dates and booleans keep their Excel types rather than becoming text")
    void writesTypedCells() throws IOException {
        ExportDocument document =
                ExportDocument.builder("typed", ExportSubdirectory.MAILCHIMP)
                        .sheet(
                                "Data",
                                COLUMNS,
                                List.of(
                                        new Row(
                                                "First",
                                                42,
                                                0.85,
                                                OffsetDateTime.parse("2026-08-01T12:00:00Z"),
                                                true,
                                                List.of("https://a", "https://b"))))
                        .build();

        ExportedFile file = serviceWithThreshold(5_000).export(document);

        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(file.filePath()))) {
            Sheet sheet = workbook.getSheet("Data");
            var row = sheet.getRow(1);

            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("First");
            assertThat(row.getCell(1).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(1).getNumericCellValue()).isEqualTo(42.0);
            assertThat(row.getCell(2).getNumericCellValue()).isEqualTo(0.85);
            assertThat(row.getCell(3).getCellType()).isEqualTo(CellType.NUMERIC); // real date
            assertThat(row.getCell(4).getBooleanCellValue()).isTrue();
            // A list becomes one readable cell rather than being dropped.
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("https://a | https://b");
        }
    }

    @Test
    @DisplayName("a null value produces a blank cell, not the text \"null\"")
    void nullsBecomeBlankCells() throws IOException {
        ExportDocument document =
                ExportDocument.builder("nulls", ExportSubdirectory.MAILCHIMP)
                        .sheet("Data", COLUMNS, List.of(new Row(null, null, null, null, null, null)))
                        .build();

        ExportedFile file = serviceWithThreshold(5_000).export(document);

        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(file.filePath()))) {
            var row = workbook.getSheet("Data").getRow(1);
            assertThat(row.getCell(0).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(row.getCell(1).getCellType()).isEqualTo(CellType.BLANK);
        }
    }

    @Test
    @DisplayName("headers come from the columns and the header row is frozen")
    void writesHeaders() throws IOException {
        ExportDocument document =
                ExportDocument.builder("headers", ExportSubdirectory.LUSHA)
                        .sheet("Data", COLUMNS, List.<Row>of())
                        .build();

        ExportedFile file = serviceWithThreshold(5_000).export(document);

        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(file.filePath()))) {
            Sheet sheet = workbook.getSheet("Data");
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Name");
            assertThat(sheet.getRow(0).getCell(5).getStringCellValue()).isEqualTo("URLs");
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
        }
    }

    @Test
    @DisplayName("metadata becomes an Execution sheet so the file explains itself later")
    void writesMetadataSheet() throws IOException {
        ExportDocument document =
                ExportDocument.builder("meta", ExportSubdirectory.IMPORTS)
                        .sheet("Data", COLUMNS, List.<Row>of())
                        .metadata("executionId", "abc-123")
                        .metadata("deduplicateBy", "COMPANY")
                        .metadata("ignored", null)
                        .build();

        ExportedFile file = serviceWithThreshold(5_000).export(document);

        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(file.filePath()))) {
            Sheet sheet = workbook.getSheet("Execution");
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("executionId");
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("abc-123");
            // A null metadata value is skipped rather than written as "null".
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("a large export streams to disk and still contains every row")
    void streamsLargeExports() throws IOException {
        List<Row> rows =
                IntStream.range(0, 3_000)
                        .mapToObj(i -> new Row("row" + i, i, 0.1, null, false, List.of()))
                        .toList();

        ExportDocument document =
                ExportDocument.builder("large", ExportSubdirectory.MAILCHIMP)
                        .sheet("Data", COLUMNS, rows)
                        .build();

        // Threshold below the row count forces the streaming writer.
        ExportedFile file = serviceWithThreshold(100).export(document);

        assertThat(file.records()).isEqualTo(3_000);
        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(file.filePath()))) {
            Sheet sheet = workbook.getSheet("Data");
            assertThat(sheet.getLastRowNum()).isEqualTo(3_000); // header + 3000
            assertThat(sheet.getRow(3_000).getCell(0).getStringCellValue()).isEqualTo("row2999");
        }
    }

    @Test
    @DisplayName("a cell longer than Excel allows is truncated instead of failing the export")
    void truncatesOversizedCells() throws IOException {
        ExportDocument document =
                ExportDocument.builder("big-cell", ExportSubdirectory.MAILCHIMP)
                        .sheet(
                                "Data",
                                COLUMNS,
                                List.of(new Row("x".repeat(40_000), 1, 0.0, null, false, List.of())))
                        .build();

        ExportedFile file = serviceWithThreshold(5_000).export(document);

        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(file.filePath()))) {
            String value = workbook.getSheet("Data").getRow(1).getCell(0).getStringCellValue();
            assertThat(value).hasSize(32_767).endsWith("...");
        }
    }

    @Test
    @DisplayName("the target subdirectory is created on demand")
    void createsSubdirectory() {
        ExportDocument document =
                ExportDocument.builder("dir", ExportSubdirectory.LUSHA)
                        .sheet("Data", COLUMNS, List.<Row>of())
                        .build();

        ExportedFile file = serviceWithThreshold(5_000).export(document);

        assertThat(file.filePath().getParent()).isEqualTo(exportRoot.resolve("lusha"));
        assertThat(Files.isDirectory(exportRoot.resolve("lusha"))).isTrue();
    }

    @Test
    @DisplayName("two sheets asking for the same name do not collide")
    void deduplicatesSheetNames() throws IOException {
        ExportDocument document =
                ExportDocument.builder("dup", ExportSubdirectory.MAILCHIMP)
                        .sheet("Data", COLUMNS, List.<Row>of())
                        .sheet("Data", COLUMNS, List.<Row>of())
                        .build();

        ExportedFile file = serviceWithThreshold(5_000).export(document);

        try (Workbook workbook = new XSSFWorkbook(Files.newInputStream(file.filePath()))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            assertThat(workbook.getSheet("Data")).isNotNull();
            assertThat(workbook.getSheet("Data_2")).isNotNull();
        }
    }
}
