package io.wangrollin.ai.examples.triage.job;

/**
 * Raised when a job identifier is unknown or its terminal record was evicted.
 */
public class TriageJobNotFoundException extends RuntimeException {
    public TriageJobNotFoundException() {
        super("Triage job was not found");
    }
}
