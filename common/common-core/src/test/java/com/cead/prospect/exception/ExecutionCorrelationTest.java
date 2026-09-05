package com.cead.prospect.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.execution.Operation;
import com.cead.prospect.infrastructure.logging.ExecutionScope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The error a caller sees must be findable in the log.
 *
 * <p>This is easy to get wrong and silent when it breaks: the exception travels out of the execution
 * scope before any handler sees it, so anything that reads the MDC late gets a different id and the
 * user is handed a correlation id that matches nothing.
 */
class ExecutionCorrelationTest {

    @Test
    @DisplayName("an exception captures the executionId of the run it was thrown in")
    void capturesExecutionIdFromScope() {
        ExecutionContext context = ExecutionContext.start(Operation.LUSHA_PROSPECT_EXPORT);

        ProspectAutomationException thrown;
        try (ExecutionScope scope = ExecutionScope.open(context)) {
            thrown = new ValidationException("something was wrong");
        }

        // Captured inside the scope, still available long after it closed.
        assertThat(thrown.executionId()).isEqualTo(context.executionId().value());
    }

    @Test
    @DisplayName("an exception thrown outside any execution has no id, rather than a wrong one")
    void noExecutionIdOutsideAScope() {
        assertThat(new ValidationException("bad request").executionId()).isNull();
    }

    @Test
    @DisplayName("nested scopes do not leak an id after they close")
    void scopeIsCleanedUp() {
        ExecutionContext context = ExecutionContext.start(Operation.MAILCHIMP_ALL_CAMPAIGNS_EXPORT);
        try (ExecutionScope scope = ExecutionScope.open(context)) {
            assertThat(new ValidationException("inside").executionId()).isNotNull();
        }
        assertThat(new ValidationException("outside").executionId()).isNull();
    }
}
