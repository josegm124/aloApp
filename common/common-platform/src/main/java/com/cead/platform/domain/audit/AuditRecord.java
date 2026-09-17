package com.cead.platform.domain.audit;

import java.time.Instant;

/**
 * One immutable entry in a product's execution audit trail - written once per Lambda call, never
 * updated. Write-only (see {@link AuditRepository}) - nothing in this codebase ever reads a row
 * back, so adding fields here is additive only: historic DynamoDB rows written before
 * {@code errorCode}/{@code durationMs} existed remain valid, untouched, unmigrated (the table is
 * schemaless; a missing attribute on an old item is simply absent, never an error).
 *
 * <p>{@code errorCode} is {@code null} on a successful execution, and the same machine-readable
 * code already returned to the caller in the SaaS error envelope on a failed one (e.g.
 * {@code "ENTITLEMENT_DENIED"}, {@code "USAGE_LIMIT_EXCEEDED"}) - never a raw exception
 * class/message, which could leak internal detail. {@code durationMs} is measured from the start
 * of the Lambda handler's own request-processing (after cold-start init, which CloudWatch's own
 * {@code Init Duration} already reports separately) to the point the audit record is written.
 *
 * <p>Never carries: document/provider content, full prompts, JWTs/access/refresh tokens, provider
 * credentials, or any other secret - only these seven fields, always.
 */
public record AuditRecord(
        String userId, String executionId, String product, String action, boolean success, Instant occurredAt, String errorCode, long durationMs) {

    public AuditRecord {
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must not be negative");
        }
        if (success && errorCode != null) {
            throw new IllegalArgumentException("errorCode must be null when success is true");
        }
    }

    public static AuditRecord success(String userId, String executionId, String product, String action, Instant occurredAt, long durationMs) {
        return new AuditRecord(userId, executionId, product, action, true, occurredAt, null, durationMs);
    }

    public static AuditRecord failure(
            String userId, String executionId, String product, String action, Instant occurredAt, long durationMs, String errorCode) {
        return new AuditRecord(userId, executionId, product, action, false, occurredAt, errorCode, durationMs);
    }
}
