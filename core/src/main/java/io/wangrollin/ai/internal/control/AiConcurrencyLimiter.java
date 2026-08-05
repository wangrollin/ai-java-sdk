package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.error.AiConcurrencyRejectedException;
import io.wangrollin.ai.error.AiException;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Fair per-client bulkhead for complete logical AI calls.
 *
 * <p>Waiting happens before provider request construction and remains under the
 * same cancellation and deadline control as transport work. A permit therefore
 * covers every retry and, for streaming calls, the returned stream lifetime.
 */
public final class AiConcurrencyLimiter {
    private static final Permit NOOP_PERMIT = () -> {
    };
    private static final AiConcurrencyLimiter UNBOUNDED = new AiConcurrencyLimiter(null, null);

    private final Integer limit;
    private final Integer maxQueuedCalls;
    private final ReentrantLock lock = new ReentrantLock(true);
    private final Condition permitAvailable = lock.newCondition();
    private int activeCalls;
    private int queuedCalls;

    private AiConcurrencyLimiter(Integer limit, Integer maxQueuedCalls) {
        if (limit != null && limit < 1) {
            throw new IllegalArgumentException("maxConcurrentCalls must be positive");
        }
        if (maxQueuedCalls != null && maxQueuedCalls < 0) {
            throw new IllegalArgumentException("maxQueuedCalls must not be negative");
        }
        if (limit == null && maxQueuedCalls != null) {
            throw new IllegalArgumentException("maxQueuedCalls requires maxConcurrentCalls");
        }
        this.limit = limit;
        this.maxQueuedCalls = maxQueuedCalls;
    }

    /**
     * Returns a limiter that never queues calls.
     *
     * @return shared unbounded limiter
     */
    public static AiConcurrencyLimiter unbounded() {
        return UNBOUNDED;
    }

    /**
     * Creates a limiter with a positive maximum number of active calls.
     *
     * @param limit maximum active logical calls
     * @return bounded limiter
     */
    public static AiConcurrencyLimiter bounded(int limit) {
        return new AiConcurrencyLimiter(limit, null);
    }

    /**
     * Creates a limiter with bounded active and waiting call counts.
     *
     * @param limit maximum active logical calls
     * @param maxQueuedCalls maximum waiting calls; zero enables fail-fast admission
     * @return bounded limiter
     */
    public static AiConcurrencyLimiter bounded(int limit, int maxQueuedCalls) {
        return new AiConcurrencyLimiter(limit, maxQueuedCalls);
    }

    /**
     * Resolves optional builder values while preserving the shared unbounded default.
     *
     * @param limit optional maximum active calls
     * @param maxQueuedCalls optional maximum waiting calls
     * @return configured limiter
     */
    public static AiConcurrencyLimiter configured(Integer limit, Integer maxQueuedCalls) {
        if (limit == null && maxQueuedCalls == null) {
            return UNBOUNDED;
        }
        return new AiConcurrencyLimiter(limit, maxQueuedCalls);
    }

    /**
     * Waits for one call slot without interrupting an application worker when
     * cancellation or a total timeout wins the wait.
     *
     * @param control call lifetime governing the queue wait
     * @param requestDescription operation description used in failures
     * @return ownership handle for the acquired slot
     */
    public Permit acquire(AiCallControl control, String requestDescription) {
        return acquire(control, requestDescription, () -> {
        });
    }

    Permit acquire(AiCallControl control, String requestDescription, Runnable queuedAction) {
        Objects.requireNonNull(control, "control must not be null");
        Objects.requireNonNull(requestDescription, "requestDescription must not be null");
        Objects.requireNonNull(queuedAction, "queuedAction must not be null");
        control.throwIfStopped(requestDescription);
        if (limit == null) {
            return NOOP_PERMIT;
        }

        // A stop signal wakes all fair waiters; each waiter then asks the call
        // control for the precise cancellation or deadline failure type.
        try (AiCallControl.Registration ignored = control.onTermination(this::signalWaiters)) {
            lock.lockInterruptibly();
            boolean queued = false;
            try {
                while (activeCalls >= limit) {
                    control.throwIfStopped(requestDescription);
                    if (!queued) {
                        if (maxQueuedCalls != null && queuedCalls >= maxQueuedCalls) {
                            throw new AiConcurrencyRejectedException(
                                    requestDescription + " was rejected because the concurrency queue is full");
                        }
                        queued = true;
                        queuedCalls++;
                        // Notify once while holding the admission lock so the
                        // tracker cannot miss a short saturation interval.
                        queuedAction.run();
                    }
                    permitAvailable.await();
                }
                control.throwIfStopped(requestDescription);
                activeCalls++;
                return new AcquiredPermit(this);
            } finally {
                if (queued) {
                    queuedCalls--;
                }
                lock.unlock();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            signalWaiters();
            throw new AiException(requestDescription + " was interrupted while waiting for a concurrency slot", e);
        }
    }

    private void release() {
        lock.lock();
        try {
            activeCalls--;
            // Wake every waiter so cancellation or interruption of the first
            // eligible thread cannot strand an otherwise available slot.
            permitAvailable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private void signalWaiters() {
        lock.lock();
        try {
            permitAvailable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** Idempotent ownership handle for one logical call slot. */
    @FunctionalInterface
    public interface Permit extends AutoCloseable {
        @Override
        void close();
    }

    private static final class AcquiredPermit implements Permit {
        private final AiConcurrencyLimiter limiter;
        private final AtomicBoolean released = new AtomicBoolean();

        private AcquiredPermit(AiConcurrencyLimiter limiter) {
            this.limiter = limiter;
        }

        @Override
        public void close() {
            if (released.compareAndSet(false, true)) {
                limiter.release();
            }
        }
    }
}
