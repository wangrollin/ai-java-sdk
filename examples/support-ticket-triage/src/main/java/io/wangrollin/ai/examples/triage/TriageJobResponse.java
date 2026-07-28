package io.wangrollin.ai.examples.triage;

import io.wangrollin.ai.examples.triage.job.TriageJobSnapshot;

/**
 * HTTP representation of an asynchronous job.
 *
 * @param jobId stable polling identifier
 * @param status lowercase lifecycle state
 * @param result structured result when processing succeeds
 * @param error safe error code when processing fails
 */
public record TriageJobResponse(
        String jobId,
        String status,
        TriageResult result,
        String error) {
    static TriageJobResponse from(TriageJobSnapshot snapshot) {
        return new TriageJobResponse(
                snapshot.jobId(),
                snapshot.status().wireValue(),
                snapshot.result(),
                snapshot.errorCode());
    }
}
