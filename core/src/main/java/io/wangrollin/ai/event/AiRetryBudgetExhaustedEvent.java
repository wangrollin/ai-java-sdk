package io.wangrollin.ai.event;

import java.util.Objects;

/**
 * Safe metadata emitted when a retryable failure cannot reserve a retry token.
 *
 * <p>This event is an observed exhaustion signal, not a live view of mutable
 * budget state. It deliberately omits model, client, endpoint, configured
 * capacity, request content, and provider response content so it can be
 * aggregated without introducing sensitive or unbounded telemetry fields.
 *
 * @param operation bounded SDK operation such as {@code chat} or {@code embedding}
 * @param stream whether the failed request expected streaming events
 * @param failedAttempt one-based attempt number whose retry was suppressed
 * @param statusCode optional retryable HTTP status; absent for transport failures
 */
public record AiRetryBudgetExhaustedEvent(
        String operation,
        boolean stream,
        int failedAttempt,
        Integer statusCode) {
    public AiRetryBudgetExhaustedEvent {
        Objects.requireNonNull(operation, "operation must not be null");
        if (operation.isBlank()) {
            throw new IllegalArgumentException("operation must not be blank");
        }
        if (failedAttempt < 1) {
            throw new IllegalArgumentException("failedAttempt must be positive");
        }
        if (statusCode != null && (statusCode < 100 || statusCode > 599)) {
            throw new IllegalArgumentException("statusCode must be a valid HTTP status");
        }
    }
}
