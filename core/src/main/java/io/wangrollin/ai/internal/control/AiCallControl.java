package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiCancellationToken;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiDeadlineExceededException;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.error.AiStreamIdleTimeoutException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Internal lifetime shared by request opening, retries, parsing, and lazy stream consumption.
 *
 * <p>A single control object preserves the first terminal reason across racing
 * cancellation, total-deadline, and stream-idle signals. Resources register
 * short cleanup actions so a blocked HTTP future or response stream can be
 * released immediately.
 */
public final class AiCallControl implements AutoCloseable {
    private static final Registration NOOP_REGISTRATION = () -> {
    };
    private static final ScheduledThreadPoolExecutor CONTROL_SCHEDULER = controlScheduler();

    private final Object monitor = new Object();
    private final Map<Long, Runnable> terminationActions = new LinkedHashMap<>();
    private final Duration streamIdleTimeout;
    private StopReason stopReason = StopReason.ACTIVE;
    private boolean closed;
    private long nextActionId;
    private AiCancellationToken.Registration cancellationRegistration = () -> {
    };
    private ScheduledFuture<?> deadlineTask;

    private AiCallControl(AiCallOptions options) {
        streamIdleTimeout = options.streamIdleTimeout();
        AiCancellationToken token = options.cancellationToken();
        cancellationRegistration = token.onCancellation(() -> stop(StopReason.CANCELLED));

        Duration totalTimeout = options.totalTimeout();
        if (totalTimeout != null && isActive()) {
            ScheduledFuture<?> scheduled = CONTROL_SCHEDULER.schedule(
                    () -> stop(StopReason.DEADLINE_EXCEEDED),
                    saturatedNanos(totalTimeout),
                    TimeUnit.NANOSECONDS);
            deadlineTask = scheduled;
            if (!isActive()) {
                scheduled.cancel(false);
            }
        }
    }

    /**
     * Starts a call lifetime from validated public options.
     *
     * @param options call controls
     * @return active call control, possibly already cancelled
     */
    public static AiCallControl start(AiCallOptions options) {
        return new AiCallControl(Objects.requireNonNull(options, "options must not be null"));
    }

    /**
     * Fails immediately when any configured call-control signal has won the race.
     *
     * @param requestDescription capitalized operation description
     */
    public void throwIfStopped(String requestDescription) {
        AiException failure = failure(requestDescription, null);
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Converts a transport cleanup failure to the call's terminal reason.
     *
     * @param requestDescription capitalized operation description
     * @param cause failure observed after a stop signal
     * @return typed call-control exception, or {@code null} while still active
     */
    public AiException failure(String requestDescription, Throwable cause) {
        Objects.requireNonNull(requestDescription, "requestDescription must not be null");
        StopReason current;
        synchronized (monitor) {
            current = stopReason;
        }
        return switch (current) {
            case CANCELLED -> cause == null
                    ? new AiCallCancelledException(requestDescription + " was cancelled")
                    : new AiCallCancelledException(requestDescription + " was cancelled", cause);
            case DEADLINE_EXCEEDED -> cause == null
                    ? new AiDeadlineExceededException(requestDescription + " exceeded its total timeout")
                    : new AiDeadlineExceededException(requestDescription + " exceeded its total timeout", cause);
            case STREAM_IDLE_TIMEOUT -> cause == null
                    ? new AiStreamIdleTimeoutException(
                            requestDescription + " exceeded its stream idle timeout")
                    : new AiStreamIdleTimeoutException(
                            requestDescription + " exceeded its stream idle timeout", cause);
            case ACTIVE -> null;
        };
    }

    /**
     * Arms the optional timeout for one blocking stream-body read.
     *
     * <p>The returned registration must be closed as soon as the read returns.
     * Scheduling per read, instead of for the whole returned stream lifetime,
     * avoids treating application processing between deltas as provider idle
     * time while still waking a read that would otherwise block indefinitely.
     *
     * @return registration that disarms this read's timeout
     */
    public Registration startStreamRead() {
        if (streamIdleTimeout == null || !isActive()) {
            return NOOP_REGISTRATION;
        }
        ScheduledFuture<?> idleTask = CONTROL_SCHEDULER.schedule(
                () -> stop(StopReason.STREAM_IDLE_TIMEOUT),
                saturatedNanos(streamIdleTimeout),
                TimeUnit.NANOSECONDS);
        Registration terminationRegistration = onTermination(() -> idleTask.cancel(false));
        if (!isActive()) {
            idleTask.cancel(false);
        }
        return () -> {
            terminationRegistration.close();
            idleTask.cancel(false);
        };
    }

    /**
     * Registers resource cleanup that runs when this call stops.
     *
     * @param action fast, idempotent cleanup action
     * @return registration that removes the action after normal completion
     */
    public Registration onTermination(Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        long id;
        boolean runImmediately;
        synchronized (monitor) {
            runImmediately = stopReason != StopReason.ACTIVE;
            if (runImmediately || closed) {
                id = -1;
            } else {
                id = nextActionId++;
                terminationActions.put(id, action);
            }
        }
        if (runImmediately) {
            runSafely(action);
        }
        if (id == -1) {
            return NOOP_REGISTRATION;
        }
        long registrationId = id;
        return () -> remove(registrationId);
    }

    /**
     * Waits for a retry delay while allowing cancellation and deadline signals
     * to wake the waiting thread without repurposing its interrupt status.
     *
     * @param delay retry delay
     * @param requestDescription capitalized operation description
     * @throws InterruptedException when the application interrupts the thread
     */
    public void await(Duration delay, String requestDescription) throws InterruptedException {
        throwIfStopped(requestDescription);
        CountDownLatch stopped = new CountDownLatch(1);
        try (Registration ignored = onTermination(stopped::countDown)) {
            stopped.await(saturatedNanos(delay), TimeUnit.NANOSECONDS);
        }
        throwIfStopped(requestDescription);
    }

    /**
     * Releases token and deadline registrations after normal completion.
     */
    @Override
    public void close() {
        AiCancellationToken.Registration tokenRegistration;
        ScheduledFuture<?> scheduled;
        synchronized (monitor) {
            if (closed) {
                return;
            }
            closed = true;
            terminationActions.clear();
            tokenRegistration = cancellationRegistration;
            scheduled = deadlineTask;
        }
        tokenRegistration.close();
        if (scheduled != null) {
            scheduled.cancel(false);
        }
    }

    private boolean isActive() {
        synchronized (monitor) {
            return stopReason == StopReason.ACTIVE && !closed;
        }
    }

    private void stop(StopReason reason) {
        List<Runnable> actions;
        ScheduledFuture<?> scheduled;
        AiCancellationToken.Registration tokenRegistration;
        synchronized (monitor) {
            if (closed || stopReason != StopReason.ACTIVE) {
                return;
            }
            stopReason = reason;
            actions = new ArrayList<>(terminationActions.values());
            terminationActions.clear();
            scheduled = deadlineTask;
            tokenRegistration = cancellationRegistration;
        }
        // Every terminal signal removes its observer from a potentially
        // long-lived application token. When another signal wins, also remove
        // the total-deadline task so it cannot retain a completed stream.
        tokenRegistration.close();
        if (reason != StopReason.DEADLINE_EXCEEDED && scheduled != null) {
            scheduled.cancel(false);
        }
        actions.forEach(AiCallControl::runSafely);
    }

    private void remove(long id) {
        synchronized (monitor) {
            terminationActions.remove(id);
        }
    }

    private static long saturatedNanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException ignored) {
            return Long.MAX_VALUE;
        }
    }

    private static ScheduledThreadPoolExecutor controlScheduler() {
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "ai-java-sdk-call-control");
            thread.setDaemon(true);
            return thread;
        };
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, factory);
        executor.setRemoveOnCancelPolicy(true);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        return executor;
    }

    private static void runSafely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ignored) {
            // Continue releasing every registered call resource even if one
            // transport-specific cleanup hook is unexpectedly faulty.
        }
    }

    private enum StopReason {
        ACTIVE,
        CANCELLED,
        DEADLINE_EXCEEDED,
        STREAM_IDLE_TIMEOUT
    }

    /**
     * Internal removable termination action.
     */
    @FunctionalInterface
    public interface Registration extends AutoCloseable {
        @Override
        void close();
    }
}
