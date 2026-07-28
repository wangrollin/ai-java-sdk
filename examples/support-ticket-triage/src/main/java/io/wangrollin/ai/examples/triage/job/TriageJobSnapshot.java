package io.wangrollin.ai.examples.triage.job;

import io.wangrollin.ai.examples.triage.TriageResult;

import java.util.Objects;

/**
 * Immutable application-owned view of an asynchronous triage job.
 *
 * <p>Failures deliberately retain only a stable error code. Provider exception
 * messages and model output must not become queryable job metadata.
 *
 * @param jobId stable job identifier
 * @param status current lifecycle state
 * @param result structured result for successful jobs
 * @param errorCode safe application error code for failed jobs
 */
public record TriageJobSnapshot(
        String jobId,
        TriageJobStatus status,
        TriageResult result,
        String errorCode) {
    public TriageJobSnapshot {
        jobId = Objects.requireNonNull(jobId, "jobId must not be null");
        status = Objects.requireNonNull(status, "status must not be null");
    }

    static TriageJobSnapshot queued(String jobId) {
        return new TriageJobSnapshot(jobId, TriageJobStatus.QUEUED, null, null);
    }

    TriageJobSnapshot processing() {
        return new TriageJobSnapshot(jobId, TriageJobStatus.PROCESSING, null, null);
    }

    TriageJobSnapshot succeeded(TriageResult triageResult) {
        return new TriageJobSnapshot(
                jobId,
                TriageJobStatus.SUCCEEDED,
                Objects.requireNonNull(triageResult, "triageResult must not be null"),
                null);
    }

    TriageJobSnapshot failed(String safeErrorCode) {
        return new TriageJobSnapshot(
                jobId,
                TriageJobStatus.FAILED,
                null,
                Objects.requireNonNull(safeErrorCode, "safeErrorCode must not be null"));
    }
}
