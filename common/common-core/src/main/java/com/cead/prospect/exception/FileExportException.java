package com.cead.prospect.exception;

/** The dataset could not be written to disk. */
public class FileExportException extends ProspectAutomationException {

    public FileExportException(String message, String technicalDetail, Throwable cause) {
        super(ErrorCode.FILE_EXPORT_ERROR, message, technicalDetail, cause);
    }
}
