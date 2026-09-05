package com.cead.prospect.domain.execution;

/**
 * Mutable counters accumulated across one execution.
 *
 * <p>This is the single source of truth for the numbers that appear both in the log line and in the
 * HTTP response, so the two can never disagree.
 */
public class ExecutionStats {

    private int recordsRequested;
    private int recordsReceived;
    private int recordsProcessed;
    private int recordsExported;
    private int duplicatesRemoved;
    private int recordsFailed;

    public void addRequested(int n) {
        recordsRequested += n;
    }

    public void addReceived(int n) {
        recordsReceived += n;
    }

    public void addProcessed(int n) {
        recordsProcessed += n;
    }

    public void addExported(int n) {
        recordsExported += n;
    }

    public void addDuplicatesRemoved(int n) {
        duplicatesRemoved += n;
    }

    public void addFailed(int n) {
        recordsFailed += n;
    }

    public int recordsRequested() {
        return recordsRequested;
    }

    public int recordsReceived() {
        return recordsReceived;
    }

    public int recordsProcessed() {
        return recordsProcessed;
    }

    public int recordsExported() {
        return recordsExported;
    }

    public int duplicatesRemoved() {
        return duplicatesRemoved;
    }

    public int recordsFailed() {
        return recordsFailed;
    }

    /**
     * Derives the overall outcome from the counters: anything failed alongside successful output is
     * a partial success, which the caller must be able to distinguish from a clean run.
     */
    public ExecutionStatus deriveStatus() {
        if (recordsFailed > 0 && recordsExported > 0) {
            return ExecutionStatus.PARTIAL_SUCCESS;
        }
        if (recordsFailed > 0) {
            return ExecutionStatus.FAILED;
        }
        return ExecutionStatus.SUCCESS;
    }
}
