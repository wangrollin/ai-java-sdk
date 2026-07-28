package io.wangrollin.ai.examples.triage.job;

/**
 * Application-owned queue seam. Production applications can replace the
 * in-memory adapter with a broker without changing the AI workflow service.
 */
interface TriageJobQueue {
    boolean offer(TriageWorkItem item);

    TriageWorkItem poll();
}
