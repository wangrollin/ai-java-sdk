package io.wangrollin.ai.examples.triage.job;

/**
 * Signals bounded local capacity without exposing queued ticket data.
 */
public class TriageQueueFullException extends RuntimeException {
    public TriageQueueFullException() {
        super("The asynchronous triage queue is full");
    }
}
