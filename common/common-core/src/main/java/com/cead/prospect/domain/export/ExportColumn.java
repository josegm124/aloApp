package com.cead.prospect.domain.export;

import java.util.function.Function;

/**
 * One column of an exported sheet: a header plus how to pull that cell out of a row object.
 *
 * <p>Keeping the accessor next to the header is what lets a new column be added in one line,
 * without touching the writer. The writer knows how to render values; it never knows what a
 * campaign or a prospect is.
 *
 * @param <T> the row type this column reads from
 */
public record ExportColumn<T>(String header, Function<T, Object> accessor) {

    public ExportColumn {
        if (header == null || header.isBlank()) {
            throw new IllegalArgumentException("column header must not be blank");
        }
        if (accessor == null) {
            throw new IllegalArgumentException("column accessor must not be null");
        }
    }

    public static <T> ExportColumn<T> of(String header, Function<T, Object> accessor) {
        return new ExportColumn<>(header, accessor);
    }

    /** Reads the cell for one row, tolerating a null row field rather than failing the export. */
    public Object valueFor(T row) {
        try {
            return accessor.apply(row);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
