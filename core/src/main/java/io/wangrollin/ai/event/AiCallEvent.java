package io.wangrollin.ai.event;

import java.time.Duration;
import java.util.Objects;

/**
 * Safe terminal metadata for one complete logical SDK call.
 *
 * <p>Unlike request-attempt events, this event is emitted once across queueing,
 * retries, parsing, and the full lifetime of a returned stream. It excludes
 * models, endpoints, prompts, outputs, provider messages, and exception text.
 *
 * @param operation bounded SDK operation name
 * @param stream whether the logical call returned a streaming response
 * @param outcome terminal outcome
 * @param duration end-to-end logical call duration
 * @param queueDuration time blocked by a configured concurrency limit
 * @param queued whether the call had to wait for a concurrency slot
 */
public record AiCallEvent(
        String operation,
        boolean stream,
        AiCallOutcome outcome,
        Duration duration,
        Duration queueDuration,
        boolean queued) {
    /**
     * Creates an event after validating its bounded timing metadata.
     */
    public AiCallEvent {
        operation = requireText(operation, "operation");
        outcome = Objects.requireNonNull(outcome, "outcome must not be null");
        duration = requireNonNegative(duration, "duration");
        queueDuration = requireNonNegative(queueDuration, "queueDuration");
        if (!queued && !queueDuration.isZero()) {
            throw new IllegalArgumentException("queueDuration must be zero when queued is false");
        }
        if (queueDuration.compareTo(duration) > 0) {
            throw new IllegalArgumentException("queueDuration must not exceed duration");
        }
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static Duration requireNonNegative(Duration value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }
}
