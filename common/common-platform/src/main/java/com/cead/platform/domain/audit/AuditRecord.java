package com.cead.platform.domain.audit;

import java.time.Instant;

/** One immutable entry in a product's execution audit trail - written once per Lambda call, never updated. */
public record AuditRecord(
        String userId, String executionId, String product, String action, boolean success, Instant occurredAt) {}
