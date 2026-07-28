package io.wangrollin.ai.examples.triage.job;

import io.wangrollin.ai.examples.triage.TriageResult;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Capacity-bounded, process-local job state for the runnable example.
 *
 * <p>Insertion order lets a new submission evict the oldest completed record.
 * Active work is never evicted: when every retained job is active, submission
 * is rejected so memory use remains bounded and observable to callers.
 */
final class InMemoryTriageJobStore {
    private final int capacity;
    private final Map<String, TriageJobSnapshot> jobs = new LinkedHashMap<>();

    InMemoryTriageJobStore(int capacity) {
        this.capacity = capacity;
    }

    synchronized TriageJobSnapshot create() {
        evictOldestTerminalJobIfNecessary();
        if (jobs.size() >= capacity) {
            throw new TriageQueueFullException();
        }

        String jobId = UUID.randomUUID().toString();
        TriageJobSnapshot snapshot = TriageJobSnapshot.queued(jobId);
        jobs.put(jobId, snapshot);
        return snapshot;
    }

    synchronized Optional<TriageJobSnapshot> find(String jobId) {
        return Optional.ofNullable(jobs.get(jobId));
    }

    synchronized void markProcessing(String jobId) {
        update(jobId, require(jobId).processing());
    }

    synchronized void markSucceeded(String jobId, TriageResult result) {
        update(jobId, require(jobId).succeeded(result));
    }

    synchronized void markFailed(String jobId, String errorCode) {
        update(jobId, require(jobId).failed(errorCode));
    }

    synchronized void remove(String jobId) {
        jobs.remove(jobId);
    }

    private TriageJobSnapshot require(String jobId) {
        TriageJobSnapshot snapshot = jobs.get(jobId);
        if (snapshot == null) {
            throw new IllegalStateException("Unknown triage job: " + jobId);
        }
        return snapshot;
    }

    private void update(String jobId, TriageJobSnapshot snapshot) {
        jobs.put(jobId, snapshot);
    }

    private void evictOldestTerminalJobIfNecessary() {
        if (jobs.size() < capacity) {
            return;
        }
        Iterator<TriageJobSnapshot> iterator = jobs.values().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().status().terminal()) {
                iterator.remove();
                return;
            }
        }
    }
}
