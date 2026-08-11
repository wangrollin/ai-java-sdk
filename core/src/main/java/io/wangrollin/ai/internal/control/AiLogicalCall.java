package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiCircuitOpenException;
import io.wangrollin.ai.error.AiConcurrencyRejectedException;
import io.wangrollin.ai.error.AiDeadlineExceededException;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.error.AiStreamIdleTimeoutException;
import io.wangrollin.ai.event.AiCallEvent;
import io.wangrollin.ai.event.AiCallOutcome;
import io.wangrollin.ai.event.AiEventListener;

import java.time.Duration;
import java.util.Objects;

/**
 * Tracks one provider-neutral call across admission, retries, and stream use.
 *
 * <p>The tracker is separate from HTTP attempt telemetry because a logical
 * call can contain several attempts and can outlive the method that opens a
 * stream. State changes are synchronized because cancellation may finish a
 * returned stream from the call-control scheduler or an application thread.
 */
public final class AiLogicalCall implements AutoCloseable {
    private final AiEventListener eventListener;
    private final String operation;
    private final boolean stream;
    private final String requestDescription;
    private final long startedNanos = System.nanoTime();
    private AiCallControl control;
    private long queueStartedNanos;
    private Duration queueDuration = Duration.ZERO;
    private boolean queued;
    private AiCallOutcome outcome;
    private boolean closed;

    private AiLogicalCall(
            AiEventListener eventListener,
            String operation,
            boolean stream,
            String requestDescription) {
        this.eventListener = Objects.requireNonNull(eventListener, "eventListener must not be null");
        this.operation = requireText(operation, "operation");
        this.stream = stream;
        this.requestDescription = requireText(requestDescription, "requestDescription");
    }

    /**
     * Starts tracking one logical call before it enters the concurrency gate.
     *
     * @param eventListener listener receiving the terminal summary
     * @param operation bounded provider-neutral operation name
     * @param stream whether the call returns a stream
     * @param requestDescription safe description used by call-control failures
     * @return new logical-call tracker
     */
    public static AiLogicalCall start(
            AiEventListener eventListener,
            String operation,
            boolean stream,
            String requestDescription) {
        return new AiLogicalCall(eventListener, operation, stream, requestDescription);
    }

    /**
     * Associates the call control used to distinguish typed terminal signals.
     *
     * @param control active control lifetime
     * @return the same control for use in a resource declaration
     */
    public synchronized AiCallControl control(AiCallControl control) {
        if (this.control != null) {
            throw new IllegalStateException("call control is already set");
        }
        this.control = Objects.requireNonNull(control, "control must not be null");
        return control;
    }

    /**
     * Enters the per-client circuit before concurrency queueing. Rejections are
     * reported back to this tracker so they retain a distinct safe outcome.
     *
     * @param circuitBreaker optional per-client circuit breaker
     * @return circuit ownership for the transport operation
     */
    public AiCircuitBreaker.Permit protect(AiCircuitBreaker circuitBreaker) {
        Objects.requireNonNull(circuitBreaker, "circuitBreaker must not be null");
        AiCallControl currentControl;
        synchronized (this) {
            currentControl = Objects.requireNonNull(control, "call control must be set before circuit admission");
        }
        currentControl.throwIfStopped(requestDescription);
        return circuitBreaker.acquire(requestDescription, this::failed);
    }

    /**
     * Acquires a client slot while measuring only time actually spent blocked.
     *
     * @param limiter per-client concurrency limiter
     * @return ownership handle for the admitted call
     */
    public AiConcurrencyLimiter.Permit acquire(AiConcurrencyLimiter limiter) {
        Objects.requireNonNull(limiter, "limiter must not be null");
        AiCallControl currentControl;
        synchronized (this) {
            currentControl = Objects.requireNonNull(control, "call control must be set before acquisition");
        }
        try {
            AiConcurrencyLimiter.Permit permit = limiter.acquire(
                    currentControl,
                    requestDescription,
                    this::markQueued);
            finishQueueWait();
            return permit;
        } catch (RuntimeException failure) {
            finishQueueWait();
            failed(failure);
            throw failure;
        }
    }

    /** Marks a normal non-streaming return before resource cleanup emits the event. */
    public synchronized void succeeded() {
        if (outcome == null) {
            outcome = AiCallOutcome.SUCCEEDED;
        }
    }

    /**
     * Preserves the first failure category observed during lazy stream use.
     *
     * @param failure terminal stream or call failure
     */
    public synchronized void failed(Throwable failure) {
        Objects.requireNonNull(failure, "failure must not be null");
        if (outcome == null) {
            outcome = outcome(failure);
        }
    }

    /**
     * Completes a returned stream normally unless a failure or control signal
     * already won, then emits the single terminal event.
     */
    public void complete() {
        AiException stopped = controlFailure();
        if (stopped == null) {
            succeeded();
        } else {
            failed(stopped);
        }
        close();
    }

    /** Emits the terminal event once; an unmarked exit is a generic failure. */
    @Override
    public void close() {
        AiCallEvent event;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            finishQueueWaitLocked();
            if (outcome == null) {
                AiException stopped = controlFailure();
                outcome = stopped == null ? AiCallOutcome.FAILED : outcome(stopped);
            }
            event = new AiCallEvent(
                    operation,
                    stream,
                    outcome,
                    elapsedSince(startedNanos),
                    queueDuration,
                    queued);
        }
        eventListener.callCompleted(event);
    }

    private synchronized void markQueued() {
        queued = true;
        queueStartedNanos = System.nanoTime();
    }

    private synchronized void finishQueueWait() {
        finishQueueWaitLocked();
    }

    private void finishQueueWaitLocked() {
        if (queued && queueStartedNanos != 0L && queueDuration.isZero()) {
            queueDuration = elapsedSince(queueStartedNanos);
        }
        queueStartedNanos = 0L;
    }

    private synchronized AiException controlFailure() {
        return control == null ? null : control.failure(requestDescription, null);
    }

    private static AiCallOutcome outcome(Throwable failure) {
        if (failure instanceof AiCallCancelledException) {
            return AiCallOutcome.CANCELLED;
        }
        if (failure instanceof AiDeadlineExceededException) {
            return AiCallOutcome.DEADLINE_EXCEEDED;
        }
        if (failure instanceof AiStreamIdleTimeoutException) {
            return AiCallOutcome.STREAM_IDLE_TIMEOUT;
        }
        if (failure instanceof AiConcurrencyRejectedException) {
            return AiCallOutcome.CONCURRENCY_REJECTED;
        }
        if (failure instanceof AiCircuitOpenException) {
            return AiCallOutcome.CIRCUIT_OPEN;
        }
        return AiCallOutcome.FAILED;
    }

    private static Duration elapsedSince(long startedNanos) {
        return Duration.ofNanos(Math.max(0L, System.nanoTime() - startedNanos));
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
