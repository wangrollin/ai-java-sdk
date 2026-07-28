package io.wangrollin.ai.examples.triage.job;

import io.wangrollin.ai.examples.triage.SupportTicket;

import java.util.Objects;

/**
 * Coordinates job state and queue publication for the HTTP boundary.
 */
public final class TriageJobCoordinator implements TriageJobOperations {
    private final TriageJobQueue queue;
    private final InMemoryTriageJobStore store;

    TriageJobCoordinator(TriageJobQueue queue, InMemoryTriageJobStore store) {
        this.queue = Objects.requireNonNull(queue, "queue must not be null");
        this.store = Objects.requireNonNull(store, "store must not be null");
    }

    /**
     * Submits a ticket without blocking on the provider call.
     *
     * @param ticket ticket to process
     * @return initial queued snapshot
     */
    @Override
    public TriageJobSnapshot submit(SupportTicket ticket) {
        Objects.requireNonNull(ticket, "ticket must not be null");
        TriageJobSnapshot snapshot = store.create();
        if (!queue.offer(new TriageWorkItem(snapshot.jobId(), ticket))) {
            // Keep state and queue publication atomic from the caller's view.
            store.remove(snapshot.jobId());
            throw new TriageQueueFullException();
        }
        return snapshot;
    }

    /**
     * Returns a job snapshot or fails with the stable not-found contract.
     *
     * @param jobId submitted identifier
     * @return current snapshot
     */
    @Override
    public TriageJobSnapshot get(String jobId) {
        Objects.requireNonNull(jobId, "jobId must not be null");
        return store.find(jobId).orElseThrow(TriageJobNotFoundException::new);
    }
}
