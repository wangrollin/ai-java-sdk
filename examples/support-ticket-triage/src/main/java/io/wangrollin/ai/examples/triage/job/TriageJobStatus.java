package io.wangrollin.ai.examples.triage.job;

/**
 * Lifecycle states exposed by the example's asynchronous triage boundary.
 */
public enum TriageJobStatus {
    QUEUED("queued"),
    PROCESSING("processing"),
    SUCCEEDED("succeeded"),
    FAILED("failed");

    private final String wireValue;

    TriageJobStatus(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the stable lowercase value used by the HTTP example.
     *
     * @return HTTP status value
     */
    public String wireValue() {
        return wireValue;
    }

    boolean terminal() {
        return this == SUCCEEDED || this == FAILED;
    }
}
