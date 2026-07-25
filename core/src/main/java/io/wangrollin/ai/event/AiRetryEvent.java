package io.wangrollin.ai.event;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/**
 * Safe metadata emitted after a failed attempt schedules another attempt.
 *
 * <p>The event exposes the effective delay and its bounded source category,
 * but deliberately excludes raw response headers and bodies so provider data
 * cannot leak through operational telemetry.
 *
 * @param operation SDK operation such as {@code chat} or {@code embedding}
 * @param model model selected for this request
 * @param baseUri configured provider base URI
 * @param path provider endpoint path
 * @param stream whether this request expects streaming events
 * @param failedAttempt one-based attempt number that triggered the retry
 * @param nextAttempt one-based attempt number that will run next
 * @param statusCode optional retryable HTTP status code
 * @param delay effective delay before the next attempt
 * @param delaySource source used to calculate the effective delay
 */
public record AiRetryEvent(
        String operation,
        String model,
        URI baseUri,
        String path,
        boolean stream,
        int failedAttempt,
        int nextAttempt,
        Integer statusCode,
        Duration delay,
        RetryDelaySource delaySource) {
    public AiRetryEvent {
        operation = requireText(operation, "operation");
        model = requireText(model, "model");
        baseUri = Objects.requireNonNull(baseUri, "baseUri must not be null");
        path = requireText(path, "path");
        if (failedAttempt < 1) {
            throw new IllegalArgumentException("failedAttempt must be positive");
        }
        if (nextAttempt != failedAttempt + 1) {
            throw new IllegalArgumentException("nextAttempt must immediately follow failedAttempt");
        }
        if (statusCode != null && (statusCode < 100 || statusCode > 599)) {
            throw new IllegalArgumentException("statusCode must be a valid HTTP status");
        }
        delay = Objects.requireNonNull(delay, "delay must not be null");
        if (delay.isNegative()) {
            throw new IllegalArgumentException("delay must not be negative");
        }
        delaySource = Objects.requireNonNull(delaySource, "delaySource must not be null");
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
