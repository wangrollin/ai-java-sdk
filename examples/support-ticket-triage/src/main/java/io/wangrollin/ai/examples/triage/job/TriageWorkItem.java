package io.wangrollin.ai.examples.triage.job;

import io.wangrollin.ai.examples.triage.SupportTicket;

import java.util.Objects;

/**
 * Internal queue payload. The HTTP-facing job snapshot intentionally does not
 * echo the original customer-authored ticket content.
 */
record TriageWorkItem(String jobId, SupportTicket ticket) {
    TriageWorkItem {
        jobId = Objects.requireNonNull(jobId, "jobId must not be null");
        ticket = Objects.requireNonNull(ticket, "ticket must not be null");
    }
}
