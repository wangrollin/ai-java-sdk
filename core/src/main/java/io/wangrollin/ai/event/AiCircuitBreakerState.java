package io.wangrollin.ai.event;

/**
 * Bounded operational states exposed by circuit-breaker transition events.
 *
 * <p>This is intentionally an event value rather than a queryable live state.
 * A snapshot API would be racy across concurrent calls and would require
 * client-identity semantics that do not belong in the shared event contract.
 */
public enum AiCircuitBreakerState {
    /** Normal calls are eligible for provider transport. */
    CLOSED,

    /** Calls are rejected until the recovery interval has elapsed. */
    OPEN,

    /** Exactly one admitted call is testing provider recovery. */
    HALF_OPEN
}
