package io.wangrollin.ai.examples.triage.job;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Bounded non-durable queue used only to keep the example runnable without
 * external infrastructure.
 */
final class InMemoryTriageJobQueue implements TriageJobQueue {
    private final BlockingQueue<TriageWorkItem> items;

    InMemoryTriageJobQueue(int capacity) {
        this.items = new ArrayBlockingQueue<>(capacity);
    }

    @Override
    public boolean offer(TriageWorkItem item) {
        return items.offer(item);
    }

    @Override
    public TriageWorkItem poll() {
        return items.poll();
    }
}
