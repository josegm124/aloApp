package com.cead.prospect.infrastructure.logging;

import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.execution.ExecutionStats;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.execution.Provider;
import com.cead.prospect.domain.execution.Stage;
import com.cead.prospect.exception.ErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Emits the application's traceability record as stable {@code key=value} lines.
 *
 * <p>There is no database, so the log file <em>is</em> the audit trail. Keeping the emission in one
 * class (instead of scattered {@code log.info("...")} calls) is what guarantees the field names,
 * their order, and the redaction rules stay identical across every operation — which is what makes
 * the file greppable months later.
 *
 * <p>A line looks like:
 *
 * <pre>
 * executionId=8f1c… operation=LUSHA_PROSPECT_EXPORT stage=EXCEL_EXPORT provider=LOCAL
 * status=SUCCESS durationMs=812 recordsReceived=150 recordsExported=137 duplicatesRemoved=13
 * </pre>
 *
 * <p>Never pass a credential, a raw dataset, or an unmasked email address to any method here.
 */
@Component
public class ExecutionLogger {

    private static final Logger log = LoggerFactory.getLogger("execution");

    /** A stage is about to run. Counters are not yet meaningful, so they are omitted. */
    public void stageStarted(ExecutionContext context, Stage stage, Provider provider) {
        log.info(line(context, stage, provider, ExecutionStatus.STARTED, false, Map.of()));
    }

    /** A stage finished successfully. Counters are included so progress is visible mid-execution. */
    public void stageSucceeded(ExecutionContext context, Stage stage, Provider provider) {
        log.info(line(context, stage, provider, ExecutionStatus.SUCCESS, true, Map.of()));
    }

    /** A stage finished successfully and has extra business keys worth recording. */
    public void stageSucceeded(
            ExecutionContext context, Stage stage, Provider provider, Map<String, Object> extra) {
        log.info(line(context, stage, provider, ExecutionStatus.SUCCESS, true, extra));
    }

    /**
     * A stage failed. Logged at WARN when the execution can still produce output, at ERROR when it
     * cannot — this is what separates the WARN and ERROR files on disk.
     */
    public void stageFailed(
            ExecutionContext context,
            Stage stage,
            Provider provider,
            ErrorCode errorCode,
            Integer httpStatus,
            String detail,
            boolean recoverable) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("errorCode", errorCode);
        if (httpStatus != null) {
            extra.put("httpStatus", httpStatus);
        }
        extra.put("detail", LogSanitizer.sanitize(detail));
        String message =
                line(
                        context,
                        stage,
                        provider,
                        recoverable ? ExecutionStatus.PARTIAL_SUCCESS : ExecutionStatus.FAILED,
                        true,
                        extra);
        if (recoverable) {
            log.warn(message);
        } else {
            log.error(message);
        }
    }

    /** The execution was refused before doing any work (validation or credit guard). */
    public void executionRejected(ExecutionContext context, ErrorCode errorCode, String reason) {
        log.warn(
                line(
                        context,
                        Stage.VALIDATION,
                        Provider.LOCAL,
                        ExecutionStatus.REJECTED,
                        false,
                        Map.of("errorCode", errorCode, "reason", LogSanitizer.sanitize(reason))));
    }

    /** Final line of an execution. Always emitted, success or failure. */
    public void executionCompleted(ExecutionContext context, ExecutionStatus status) {
        log.info(line(context, Stage.COMPLETED, Provider.LOCAL, status, true, Map.of()));
    }

    private String line(
            ExecutionContext context,
            Stage stage,
            Provider provider,
            ExecutionStatus status,
            boolean includeCounters,
            Map<String, Object> extra) {

        StringBuilder sb = new StringBuilder(256);
        append(sb, "executionId", context.executionId().value());
        append(sb, "operation", context.operation());
        append(sb, "stage", stage);
        append(sb, "provider", provider);
        append(sb, "status", status);
        append(sb, "durationMs", context.durationMs());

        if (includeCounters) {
            ExecutionStats s = context.stats();
            append(sb, "recordsRequested", s.recordsRequested());
            append(sb, "recordsReceived", s.recordsReceived());
            append(sb, "recordsProcessed", s.recordsProcessed());
            append(sb, "recordsExported", s.recordsExported());
            append(sb, "duplicatesRemoved", s.duplicatesRemoved());
            append(sb, "recordsFailed", s.recordsFailed());
        }

        context.attributes().forEach((k, v) -> append(sb, k, v));
        extra.forEach((k, v) -> append(sb, k, v));

        return sb.toString().trim();
    }

    private void append(StringBuilder sb, String key, Object value) {
        sb.append(key).append('=').append(LogSanitizer.value(value)).append(' ');
    }
}
