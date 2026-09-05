package com.cead.prospect.domain.execution;

/**
 * The step within an execution that a log line refers to.
 *
 * <p>Keeping this an enum (rather than free text) is what makes the log file greppable: every
 * execution emits the same stage vocabulary in the same order.
 */
public enum Stage {
    VALIDATION,
    SECRET_LOOKUP,
    MAILCHIMP_REQUEST,
    LUSHA_SEARCH_REQUEST,
    LUSHA_ENRICH_REQUEST,
    NORMALIZATION,
    DEDUPLICATION,
    RECORD_VALIDATION,
    MAILCHIMP_IMPORT,
    EXCEL_EXPORT,
    FILE_IMPORT,
    CAMPAIGN_CREATION,
    COMPLETED
}
