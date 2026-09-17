package com.cead.platform.domain.audit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * One-line {@link AuditRecord} construction for the common Lambda-handler shape: a
 * {@code startedAt} captured at the top of {@code handleRequest}, a {@code success}/
 * {@code errorCode} pair decided by the time the {@code finally} block runs. Every product's
 * Lambda handler follows this exact pattern (release hardening, 2026) - this only exists to keep
 * each of those ~20 call sites to one line instead of duplicating the
 * success-vs-failure-factory-method branch and the {@code Duration.between(...).toMillis()} call
 * everywhere.
 */
public final class LambdaAudit {

    private LambdaAudit() {}

    public static AuditRecord of(
            String userId, String executionId, String product, String action, boolean success, String errorCode, Instant startedAt, Clock clock) {
        long durationMs = Duration.between(startedAt, clock.instant()).toMillis();
        return success
                ? AuditRecord.success(userId, executionId, product, action, clock.instant(), durationMs)
                : AuditRecord.failure(userId, executionId, product, action, clock.instant(), durationMs, errorCode);
    }
}
