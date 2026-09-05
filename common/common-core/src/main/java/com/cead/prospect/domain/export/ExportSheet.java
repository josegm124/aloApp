package com.cead.prospect.domain.export;

import java.util.List;

/**
 * A named sheet: its columns and its rows.
 *
 * @param <T> the row type
 */
public record ExportSheet<T>(String name, List<ExportColumn<T>> columns, List<T> rows) {

    public ExportSheet {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("sheet name must not be blank");
        }
        columns = List.copyOf(columns);
        rows = List.copyOf(rows);
    }

    public int rowCount() {
        return rows.size();
    }

    /**
     * Renders row {@code index} as a list of cell values, in column order.
     *
     * <p>Lives here rather than in the writer so that a format-specific writer (xlsx today, csv or
     * json tomorrow) needs no knowledge of the generic type.
     */
    public List<Object> cellsAt(int index) {
        T row = rows.get(index);
        return columns.stream().map(c -> c.valueFor(row)).toList();
    }

    public List<String> headers() {
        return columns.stream().map(ExportColumn::header).toList();
    }
}
