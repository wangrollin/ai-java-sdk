package io.wangrollin.ai.event;

/**
 * Bounded terminal outcomes for one logical SDK call.
 *
 * <p>The enum deliberately avoids provider messages and application data so it
 * is safe to use as a metric tag or tracing attribute.
 */
public enum AiCallOutcome {
    /** The call returned normally or a returned stream ended or was closed. */
    SUCCEEDED,

    /** The call failed for a reason other than an SDK call-control signal. */
    FAILED,

    /** An application-owned cancellation token stopped the call. */
    CANCELLED,

    /** The complete logical call exceeded its configured total timeout. */
    DEADLINE_EXCEEDED,

    /** A blocked provider stream read exceeded its configured idle timeout. */
    STREAM_IDLE_TIMEOUT,

    /** A bounded per-client concurrency queue had no remaining capacity. */
    CONCURRENCY_REJECTED,

    /** A client-local circuit breaker rejected the call before transport. */
    CIRCUIT_OPEN
}
