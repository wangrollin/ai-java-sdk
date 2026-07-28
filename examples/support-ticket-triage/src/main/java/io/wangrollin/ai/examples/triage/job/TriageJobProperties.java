package io.wangrollin.ai.examples.triage.job;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local controls for the example's bounded in-memory job runner.
 *
 * <p>These settings belong to the example application, not to the SDK. A real
 * deployment should replace this adapter with durable broker and job storage.
 */
@ConfigurationProperties("triage.jobs")
public class TriageJobProperties {
    private int capacity = 100;
    private long pollDelayMs = 100;

    public int getCapacity() {
        return capacity;
    }

    public void setCapacity(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("triage.jobs.capacity must be positive");
        }
        this.capacity = capacity;
    }

    public long getPollDelayMs() {
        return pollDelayMs;
    }

    public void setPollDelayMs(long pollDelayMs) {
        if (pollDelayMs < 1) {
            throw new IllegalArgumentException("triage.jobs.poll-delay-ms must be positive");
        }
        this.pollDelayMs = pollDelayMs;
    }
}
