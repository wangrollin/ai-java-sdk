package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.client.CircuitBreakerPolicy;
import io.wangrollin.ai.error.AiCircuitOpenException;
import io.wangrollin.ai.event.AiCircuitBreakerEvent;
import io.wangrollin.ai.event.AiCircuitBreakerState;
import io.wangrollin.ai.event.AiCircuitBreakerTransitionReason;
import io.wangrollin.ai.event.AiEventListener;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Thread-safe per-client circuit state shared by every provider operation.
 *
 * <p>A generation prevents late results from calls admitted before an open or
 * recovery transition from overwriting newer state. The open interval uses a
 * monotonic clock so wall-clock adjustments cannot delay or accelerate probes.
 */
public final class AiCircuitBreaker {
    private static final Permit UNTRACKED_PERMIT = new Permit();
    private static final AiCircuitBreaker DISABLED = new AiCircuitBreaker(null, AiEventListener.NOOP);

    private final CircuitBreakerPolicy policy;
    private final AiEventListener eventListener;
    private final long openDurationNanos;
    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long generation;
    private long openedAtNanos;
    private boolean probeInFlight;

    private AiCircuitBreaker(CircuitBreakerPolicy policy, AiEventListener eventListener) {
        this.policy = policy;
        this.eventListener = Objects.requireNonNull(eventListener, "eventListener must not be null");
        this.openDurationNanos = policy == null ? 0L : policy.openDuration().toNanos();
    }

    /** Resolves an optional policy while preserving a no-allocation disabled path. */
    public static AiCircuitBreaker configured(CircuitBreakerPolicy policy, AiEventListener eventListener) {
        Objects.requireNonNull(eventListener, "eventListener must not be null");
        return policy == null ? DISABLED : new AiCircuitBreaker(policy, eventListener);
    }

    /** Returns a permit that performs no circuit tracking for legacy executor callers. */
    public static Permit untrackedPermit() {
        return UNTRACKED_PERMIT;
    }

    /**
     * Admits a call in the closed state or reserves the sole half-open probe.
     * The rejection listener lets logical-call telemetry retain the typed
     * outcome even when rejection happens during resource initialization.
     */
    public Permit acquire(String requestDescription, Consumer<RuntimeException> rejectionListener) {
        Objects.requireNonNull(requestDescription, "requestDescription must not be null");
        Objects.requireNonNull(rejectionListener, "rejectionListener must not be null");
        if (policy == null) {
            return UNTRACKED_PERMIT;
        }

        synchronized (this) {
            if (state == State.CLOSED) {
                return new Permit(this, generation, false, requestDescription, rejectionListener);
            }
            long now = System.nanoTime();
            if (now - openedAtNanos < openDurationNanos || probeInFlight) {
                throw rejected(requestDescription, rejectionListener);
            }
            probeInFlight = true;
            Permit permit = new Permit(this, generation, true, requestDescription, rejectionListener);
            try {
                emitTransition(
                        AiCircuitBreakerState.OPEN,
                        AiCircuitBreakerState.HALF_OPEN,
                        AiCircuitBreakerTransitionReason.RECOVERY_PROBE_STARTED);
                return permit;
            } catch (RuntimeException | Error listenerFailure) {
                // Lifecycle listeners run synchronously throughout the SDK. If
                // one rejects this transition, release the reservation because
                // no caller received the permit that would otherwise abandon it.
                probeInFlight = false;
                throw listenerFailure;
            }
        }
    }

    private synchronized boolean isStillAdmitted(long permitGeneration, boolean probe) {
        if (permitGeneration != generation) {
            return false;
        }
        return probe ? state == State.OPEN && probeInFlight : state == State.CLOSED;
    }

    private synchronized void recordResponse(long permitGeneration, boolean probe, int statusCode) {
        if (!matches(permitGeneration, probe)) {
            return;
        }
        if (policy.failureStatusCodes().contains(statusCode)) {
            recordFailure(probe);
        } else {
            closeCircuit();
        }
    }

    private synchronized void recordTransportFailure(long permitGeneration, boolean probe) {
        if (matches(permitGeneration, probe)) {
            recordFailure(probe);
        }
    }

    private synchronized void abandon(long permitGeneration, boolean probe) {
        if (probe && permitGeneration == generation && state == State.OPEN) {
            // Cancellation or another local failure did not test provider
            // recovery, so make another probe immediately eligible.
            probeInFlight = false;
            emitTransition(
                    AiCircuitBreakerState.HALF_OPEN,
                    AiCircuitBreakerState.OPEN,
                    AiCircuitBreakerTransitionReason.RECOVERY_PROBE_ABANDONED);
        }
    }

    private boolean matches(long permitGeneration, boolean probe) {
        return permitGeneration == generation
                && (probe ? state == State.OPEN && probeInFlight : state == State.CLOSED);
    }

    private void recordFailure(boolean probe) {
        if (probe || ++consecutiveFailures >= policy.failureThreshold()) {
            state = State.OPEN;
            consecutiveFailures = 0;
            probeInFlight = false;
            generation++;
            openedAtNanos = System.nanoTime();
            emitTransition(
                    probe ? AiCircuitBreakerState.HALF_OPEN : AiCircuitBreakerState.CLOSED,
                    AiCircuitBreakerState.OPEN,
                    probe
                            ? AiCircuitBreakerTransitionReason.RECOVERY_PROBE_FAILED
                            : AiCircuitBreakerTransitionReason.FAILURE_THRESHOLD_REACHED);
        }
    }

    private void closeCircuit() {
        consecutiveFailures = 0;
        probeInFlight = false;
        if (state == State.OPEN) {
            state = State.CLOSED;
            generation++;
            emitTransition(
                    AiCircuitBreakerState.HALF_OPEN,
                    AiCircuitBreakerState.CLOSED,
                    AiCircuitBreakerTransitionReason.RECOVERY_PROBE_SUCCEEDED);
        }
    }

    private void emitTransition(
            AiCircuitBreakerState previousState,
            AiCircuitBreakerState currentState,
            AiCircuitBreakerTransitionReason reason) {
        eventListener.circuitBreakerStateChanged(new AiCircuitBreakerEvent(
                previousState,
                currentState,
                reason));
    }

    private static AiCircuitOpenException rejected(
            String requestDescription,
            Consumer<RuntimeException> rejectionListener) {
        AiCircuitOpenException failure = new AiCircuitOpenException(
                requestDescription + " was rejected because the circuit breaker is open");
        rejectionListener.accept(failure);
        return failure;
    }

    private enum State {
        CLOSED,
        OPEN
    }

    /** Ownership handle for one admitted logical transport operation. */
    public static final class Permit implements AutoCloseable {
        private final AiCircuitBreaker breaker;
        private final long generation;
        private final boolean probe;
        private final String requestDescription;
        private final Consumer<RuntimeException> rejectionListener;
        private final AtomicBoolean completed = new AtomicBoolean();

        private Permit() {
            this(null, 0L, false, null, null);
            completed.set(true);
        }

        private Permit(
                AiCircuitBreaker breaker,
                long generation,
                boolean probe,
                String requestDescription,
                Consumer<RuntimeException> rejectionListener) {
            this.breaker = breaker;
            this.generation = generation;
            this.probe = probe;
            this.requestDescription = requestDescription;
            this.rejectionListener = rejectionListener;
        }

        /** Revalidates admission after local queueing and before payload diagnostics or transport. */
        public void ensureAdmitted() {
            if (breaker != null && !breaker.isStillAdmitted(generation, probe)
                    && completed.compareAndSet(false, true)) {
                throw rejected(requestDescription, rejectionListener);
            }
        }

        /** Records the one terminal provider response after retries have finished. */
        public void recordResponse(int statusCode) {
            if (breaker != null && completed.compareAndSet(false, true)) {
                breaker.recordResponse(generation, probe, statusCode);
            }
        }

        /** Records one terminal transport failure after retries have finished. */
        public void recordTransportFailure() {
            if (breaker != null && completed.compareAndSet(false, true)) {
                breaker.recordTransportFailure(generation, probe);
            }
        }

        /** Releases an unused half-open reservation without changing failure history. */
        @Override
        public void close() {
            if (breaker != null && completed.compareAndSet(false, true)) {
                breaker.abandon(generation, probe);
            }
        }
    }
}
