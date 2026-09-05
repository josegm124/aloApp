package com.cead.prospect.domain.execution;

/** Outcome of an execution or of a single stage within it. */
public enum ExecutionStatus {
    /** The stage has begun. */
    STARTED,
    /** Everything requested completed. */
    SUCCESS,
    /** The operation produced output, but some records failed. See recordsFailed. */
    PARTIAL_SUCCESS,
    /** The operation produced no usable output. */
    FAILED,
    /** The operation was refused before doing any work (validation, credit guard). */
    REJECTED
}
