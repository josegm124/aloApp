package com.cead.meeting.domain.document;

/** Lifecycle of an uploaded document, per §9's required states. */
public enum DocumentStatus {
    PENDING,
    PROCESSING,
    READY,
    FAILED
}
