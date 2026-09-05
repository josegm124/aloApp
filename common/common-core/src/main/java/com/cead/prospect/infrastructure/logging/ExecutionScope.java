package com.cead.prospect.infrastructure.logging;

import com.cead.prospect.domain.execution.ExecutionContext;
import org.slf4j.MDC;

/**
 * Binds an execution's identity to the current thread so that <em>every</em> log line emitted while
 * it is open carries {@code executionId} and {@code operation} — including lines written by Spring
 * or by a third-party library that knows nothing about this application.
 *
 * <p>Use with try-with-resources; the MDC keys are always removed, even on failure:
 *
 * <pre>{@code
 * try (ExecutionScope scope = ExecutionScope.open(context)) {
 *     ...
 * }
 * }</pre>
 */
public final class ExecutionScope implements AutoCloseable {

    public static final String MDC_EXECUTION_ID = "executionId";
    public static final String MDC_OPERATION = "operation";

    private ExecutionScope() {}

    public static ExecutionScope open(ExecutionContext context) {
        MDC.put(MDC_EXECUTION_ID, context.executionId().value());
        MDC.put(MDC_OPERATION, context.operation().name());
        return new ExecutionScope();
    }

    @Override
    public void close() {
        MDC.remove(MDC_EXECUTION_ID);
        MDC.remove(MDC_OPERATION);
    }
}
