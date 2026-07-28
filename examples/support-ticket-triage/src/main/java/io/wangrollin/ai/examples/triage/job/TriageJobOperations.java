package io.wangrollin.ai.examples.triage.job;

import io.wangrollin.ai.examples.triage.SupportTicket;

/**
 * Narrow application service used by the asynchronous HTTP boundary.
 */
public interface TriageJobOperations {
    TriageJobSnapshot submit(SupportTicket ticket);

    TriageJobSnapshot get(String jobId);
}
