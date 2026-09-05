package com.cead.prospect.domain.export;

/**
 * Where an export lands under the configured base directory.
 *
 * <p>An enum instead of a caller-supplied path: the caller cannot write outside the export root,
 * and the on-disk layout stays predictable for whoever (or whatever) collects the files later.
 */
public enum ExportSubdirectory {
    MAILCHIMP("mailchimp"),
    LUSHA("lusha"),
    IMPORTS("imports");

    private final String directoryName;

    ExportSubdirectory(String directoryName) {
        this.directoryName = directoryName;
    }

    public String directoryName() {
        return directoryName;
    }
}
