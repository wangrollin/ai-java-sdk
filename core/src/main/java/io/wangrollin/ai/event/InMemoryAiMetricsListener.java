package io.wangrollin.ai.event;

import io.wangrollin.ai.chat.ChatUsage;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Thread-safe in-memory metrics collector backed by {@link AiEventListener}.
 *
 * <p>This listener is intentionally dependency-free. Applications that already
 * use Micrometer, OpenTelemetry, or another telemetry system can either read
 * {@link #snapshot()} periodically or implement {@link AiEventListener}
 * directly and translate the same safe lifecycle fields into their own metric
 * instruments.
 */
public final class InMemoryAiMetricsListener implements AiEventListener {
    private long startedCount;
    private long succeededCount;
    private long failedCount;
    private Duration totalDuration = Duration.ZERO;
    private long promptTokens;
    private long completionTokens;
    private long totalTokens;
    private long retryScheduledCount;
    private Duration totalRetryDelay = Duration.ZERO;
    private long retryBudgetExhaustedCount;
    private long circuitBreakerTransitionCount;
    private long logicalCallCount;
    private long failedLogicalCallCount;
    private long queuedLogicalCallCount;
    private Duration totalLogicalCallDuration = Duration.ZERO;
    private Duration totalQueueDuration = Duration.ZERO;
    private final Map<String, Long> startedByOperation = new HashMap<>();
    private final Map<String, Long> succeededByOperation = new HashMap<>();
    private final Map<String, Long> failedByOperation = new HashMap<>();
    private final Map<String, Long> terminalByModel = new HashMap<>();
    private final Map<Integer, Long> terminalByStatusCode = new HashMap<>();
    private final Map<String, Long> failuresByExceptionType = new HashMap<>();
    private final Map<RetryDelaySource, Long> retriesByDelaySource = new HashMap<>();
    private final Map<String, Long> logicalCallsByOperation = new HashMap<>();
    private final Map<AiCallOutcome, Long> logicalCallsByOutcome = new HashMap<>();
    private final Map<AiCircuitBreakerTransitionReason, Long> circuitBreakerTransitionsByReason = new HashMap<>();

    /**
     * Creates an empty in-memory metrics listener.
     *
     * @return metrics listener
     */
    public static InMemoryAiMetricsListener create() {
        return new InMemoryAiMetricsListener();
    }

    @Override
    public synchronized void requestStarted(AiRequestEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        startedCount++;
        increment(startedByOperation, event.operation());
    }

    @Override
    public synchronized void requestSucceeded(AiResponseEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        succeededCount++;
        totalDuration = totalDuration.plus(event.duration());
        increment(succeededByOperation, event.operation());
        increment(terminalByModel, event.model());
        increment(terminalByStatusCode, event.statusCode());
        addUsage(event.usage());
    }

    @Override
    public synchronized void requestFailed(AiFailureEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        failedCount++;
        totalDuration = totalDuration.plus(event.duration());
        increment(failedByOperation, event.operation());
        increment(terminalByModel, event.model());
        if (event.statusCode() != null) {
            increment(terminalByStatusCode, event.statusCode());
        }
        increment(failuresByExceptionType, event.exceptionType());
    }

    @Override
    public synchronized void requestRetryScheduled(AiRetryEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        retryScheduledCount++;
        totalRetryDelay = totalRetryDelay.plus(event.delay());
        increment(retriesByDelaySource, event.delaySource());
    }

    @Override
    public synchronized void retryBudgetExhausted(AiRetryBudgetExhaustedEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        retryBudgetExhaustedCount++;
    }

    @Override
    public synchronized void circuitBreakerStateChanged(AiCircuitBreakerEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        circuitBreakerTransitionCount++;
        increment(circuitBreakerTransitionsByReason, event.reason());
    }

    @Override
    public synchronized void callCompleted(AiCallEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        logicalCallCount++;
        if (event.outcome() != AiCallOutcome.SUCCEEDED) {
            failedLogicalCallCount++;
        }
        if (event.queued()) {
            queuedLogicalCallCount++;
        }
        totalLogicalCallDuration = totalLogicalCallDuration.plus(event.duration());
        totalQueueDuration = totalQueueDuration.plus(event.queueDuration());
        increment(logicalCallsByOperation, event.operation());
        increment(logicalCallsByOutcome, event.outcome());
    }

    /**
     * Returns an immutable point-in-time snapshot of all collected metrics.
     *
     * @return current metrics snapshot
     */
    public synchronized AiMetricsSnapshot snapshot() {
        return new AiMetricsSnapshot(
                startedCount,
                succeededCount,
                failedCount,
                totalDuration,
                promptTokens,
                completionTokens,
                totalTokens,
                startedByOperation,
                succeededByOperation,
                failedByOperation,
                terminalByModel,
                terminalByStatusCode,
                failuresByExceptionType,
                retryScheduledCount,
                totalRetryDelay,
                retriesByDelaySource,
                logicalCallCount,
                failedLogicalCallCount,
                queuedLogicalCallCount,
                totalLogicalCallDuration,
                totalQueueDuration,
                logicalCallsByOperation,
                logicalCallsByOutcome,
                retryBudgetExhaustedCount,
                circuitBreakerTransitionCount,
                circuitBreakerTransitionsByReason);
    }

    /**
     * Clears all counters. This is useful for tests and short-lived diagnostic
     * windows where the same listener instance is reused.
     */
    public synchronized void reset() {
        startedCount = 0;
        succeededCount = 0;
        failedCount = 0;
        totalDuration = Duration.ZERO;
        promptTokens = 0;
        completionTokens = 0;
        totalTokens = 0;
        retryScheduledCount = 0;
        totalRetryDelay = Duration.ZERO;
        retryBudgetExhaustedCount = 0;
        circuitBreakerTransitionCount = 0;
        logicalCallCount = 0;
        failedLogicalCallCount = 0;
        queuedLogicalCallCount = 0;
        totalLogicalCallDuration = Duration.ZERO;
        totalQueueDuration = Duration.ZERO;
        startedByOperation.clear();
        succeededByOperation.clear();
        failedByOperation.clear();
        terminalByModel.clear();
        terminalByStatusCode.clear();
        failuresByExceptionType.clear();
        retriesByDelaySource.clear();
        logicalCallsByOperation.clear();
        logicalCallsByOutcome.clear();
        circuitBreakerTransitionsByReason.clear();
    }

    private void addUsage(ChatUsage usage) {
        if (usage == null) {
            return;
        }
        promptTokens += usage.promptTokens();
        completionTokens += usage.completionTokens();
        totalTokens += usage.totalTokens();
    }

    private static <K> void increment(Map<K, Long> counts, K key) {
        counts.merge(key, 1L, Long::sum);
    }
}
