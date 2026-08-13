package io.wangrollin.ai.event;

/**
 * Receives safe request lifecycle events for diagnostics, metrics, or tracing.
 *
 * <p>Event payloads intentionally exclude API keys, prompts, model outputs,
 * tool arguments, and raw provider bodies so applications can connect this
 * listener to operational systems without accidentally logging sensitive data.
 */
public interface AiEventListener {
    /**
     * Listener that ignores every event.
     */
    AiEventListener NOOP = new AiEventListener() {
    };

    /**
     * Called before one HTTP attempt is sent.
     *
     * @param event safe request metadata
     */
    default void requestStarted(AiRequestEvent event) {
    }

    /**
     * Called after one HTTP attempt succeeds with a 2xx response and is parsed
     * far enough to expose safe response metadata.
     *
     * @param event safe response metadata
     */
    default void requestSucceeded(AiResponseEvent event) {
    }

    /**
     * Called after one HTTP attempt fails, including retryable provider
     * statuses, transport failures, response parsing failures, and stream
     * consumption failures.
     *
     * @param event safe failure metadata
     */
    default void requestFailed(AiFailureEvent event) {
    }

    /**
     * Called after a retryable failure has scheduled the next HTTP attempt and
     * before the SDK waits for the effective retry delay.
     *
     * @param event safe retry scheduling metadata
     */
    default void requestRetryScheduled(AiRetryEvent event) {
    }

    /**
     * Called when a retryable provider response or transport failure cannot
     * schedule another attempt because the client's retry budget is exhausted.
     * This is an instantaneous observation rather than a live budget gauge.
     *
     * @param event bounded retry-budget exhaustion metadata
     */
    default void retryBudgetExhausted(AiRetryBudgetExhaustedEvent event) {
    }

    /**
     * Called after a configured client circuit changes state. This event is a
     * historical transition signal rather than a queryable live-state API.
     *
     * @param event bounded circuit-breaker transition metadata
     */
    default void circuitBreakerStateChanged(AiCircuitBreakerEvent event) {
    }

    /**
     * Called once when a complete logical SDK call ends. The duration covers
     * concurrency queueing, every HTTP attempt and retry delay, parsing, and a
     * returned stream's lifetime.
     *
     * @param event safe logical-call metadata
     */
    default void callCompleted(AiCallEvent event) {
    }
}
