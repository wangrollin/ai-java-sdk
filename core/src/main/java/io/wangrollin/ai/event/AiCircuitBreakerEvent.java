package io.wangrollin.ai.event;

import java.util.Objects;

/**
 * Safe metadata emitted when a configured client circuit changes state.
 *
 * <p>The event deliberately omits client names, operations, models, endpoints,
 * policy thresholds, response statuses, exception details, and provider
 * content. Its enum-only fields remain safe and bounded when one listener is
 * shared by a default client and several named clients.
 *
 * @param previousState state before the transition
 * @param currentState state after the transition
 * @param reason bounded reason that caused the transition
 */
public record AiCircuitBreakerEvent(
        AiCircuitBreakerState previousState,
        AiCircuitBreakerState currentState,
        AiCircuitBreakerTransitionReason reason) {
    public AiCircuitBreakerEvent {
        Objects.requireNonNull(previousState, "previousState must not be null");
        Objects.requireNonNull(currentState, "currentState must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        if (!isValid(previousState, currentState, reason)) {
            throw new IllegalArgumentException(
                    "reason does not describe the supplied circuit-breaker states");
        }
    }

    private static boolean isValid(
            AiCircuitBreakerState previousState,
            AiCircuitBreakerState currentState,
            AiCircuitBreakerTransitionReason reason) {
        return switch (reason) {
            case FAILURE_THRESHOLD_REACHED -> previousState == AiCircuitBreakerState.CLOSED
                    && currentState == AiCircuitBreakerState.OPEN;
            case RECOVERY_PROBE_STARTED -> previousState == AiCircuitBreakerState.OPEN
                    && currentState == AiCircuitBreakerState.HALF_OPEN;
            case RECOVERY_PROBE_SUCCEEDED -> previousState == AiCircuitBreakerState.HALF_OPEN
                    && currentState == AiCircuitBreakerState.CLOSED;
            case RECOVERY_PROBE_FAILED, RECOVERY_PROBE_ABANDONED ->
                    previousState == AiCircuitBreakerState.HALF_OPEN
                            && currentState == AiCircuitBreakerState.OPEN;
        };
    }
}
