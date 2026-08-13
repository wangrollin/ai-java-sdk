package io.wangrollin.ai.event;

/**
 * Bounded reasons for circuit-breaker state transitions.
 */
public enum AiCircuitBreakerTransitionReason {
    /** Consecutive terminal failures reached the configured threshold. */
    FAILURE_THRESHOLD_REACHED,

    /** The open interval elapsed and one recovery probe was reserved. */
    RECOVERY_PROBE_STARTED,

    /** The recovery probe received a provider response that closes the circuit. */
    RECOVERY_PROBE_SUCCEEDED,

    /** The recovery probe ended with a configured provider or transport failure. */
    RECOVERY_PROBE_FAILED,

    /** Local cancellation or failure released a probe without testing recovery. */
    RECOVERY_PROBE_ABANDONED
}
