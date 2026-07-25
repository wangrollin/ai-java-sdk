package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.chat.ChatUsage;
import io.wangrollin.ai.client.RetryPolicy;
import io.wangrollin.ai.diagnostic.AiPayloadDiagnosticsListener;
import io.wangrollin.ai.diagnostic.AiPayloadFailureEvent;
import io.wangrollin.ai.diagnostic.AiPayloadRequestEvent;
import io.wangrollin.ai.diagnostic.AiPayloadResponseEvent;
import io.wangrollin.ai.diagnostic.AiRedactionPolicy;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.event.AiEventListener;
import io.wangrollin.ai.event.AiFailureEvent;
import io.wangrollin.ai.event.AiRequestEvent;
import io.wangrollin.ai.event.AiResponseEvent;
import io.wangrollin.ai.event.AiRetryEvent;
import io.wangrollin.ai.event.RetryDelaySource;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * Shared HTTP execution path for SDK operations.
 *
 * <p>This class owns retry, lifecycle event emission, and opt-in redacted
 * payload diagnostics so future provider endpoints can reuse the same
 * production behavior without duplicating transport control flow.
 */
public final class AiHttpExecutor {
    private final HttpClient httpClient;
    private final RetryPolicy retryPolicy;
    private final AiEventListener eventListener;
    private final AiPayloadDiagnosticsListener payloadDiagnosticsListener;
    private final AiRedactionPolicy redactionPolicy;
    private final URI baseUri;
    private final Clock clock;
    private final DoubleSupplier random;
    private final RetrySleeper sleeper;

    public AiHttpExecutor(
            HttpClient httpClient,
            RetryPolicy retryPolicy,
            AiEventListener eventListener,
            AiPayloadDiagnosticsListener payloadDiagnosticsListener,
            AiRedactionPolicy redactionPolicy,
            URI baseUri) {
        this(
                httpClient,
                retryPolicy,
                eventListener,
                payloadDiagnosticsListener,
                redactionPolicy,
                baseUri,
                Clock.systemUTC(),
                () -> ThreadLocalRandom.current().nextDouble(),
                delay -> Thread.sleep(delay.toMillis()));
    }

    AiHttpExecutor(
            HttpClient httpClient,
            RetryPolicy retryPolicy,
            AiEventListener eventListener,
            AiPayloadDiagnosticsListener payloadDiagnosticsListener,
            AiRedactionPolicy redactionPolicy,
            URI baseUri,
            Clock clock,
            DoubleSupplier random,
            RetrySleeper sleeper) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy must not be null");
        this.eventListener = Objects.requireNonNull(eventListener, "eventListener must not be null");
        this.payloadDiagnosticsListener = Objects.requireNonNull(
                payloadDiagnosticsListener,
                "payloadDiagnosticsListener must not be null");
        this.redactionPolicy = Objects.requireNonNull(redactionPolicy, "redactionPolicy must not be null");
        this.baseUri = Objects.requireNonNull(baseUri, "baseUri must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.random = Objects.requireNonNull(random, "random must not be null");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper must not be null");
    }

    public <T> AiHttpResult<T> send(AiHttpRequestSpec spec, HttpResponse.BodyHandler<T> bodyHandler) {
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(bodyHandler, "bodyHandler must not be null");
        emitPayloadRequest(spec.operation(), spec.model(), spec.path(), spec.stream(), spec.payloadBody());
        for (int attempt = 1; attempt <= retryPolicy.maxAttempts(); attempt++) {
            emitStarted(spec.operation(), spec.model(), spec.path(), spec.stream(), attempt);
            long startNanos = System.nanoTime();
            try {
                HttpResponse<T> response = httpClient.send(spec.request(), bodyHandler);
                Duration duration = elapsedSince(startNanos);
                if (!shouldRetryResponse(response.statusCode(), attempt)) {
                    return new AiHttpResult<>(response, attempt, duration);
                }
                emitRetriedPayloadFailure(
                        spec.operation(),
                        spec.model(),
                        spec.path(),
                        spec.stream(),
                        response.statusCode(),
                        response.body());
                emitFailure(
                        spec.operation(),
                        spec.model(),
                        spec.path(),
                        spec.stream(),
                        attempt,
                        response.statusCode(),
                        duration,
                        retryableStatusException(capitalize(spec.requestDescription()), response.statusCode()));
                closeRetriedBody(response.body());
                RetrySchedule schedule = retrySchedule(response.headers(), attempt + 1);
                emitRetryScheduled(spec, attempt, response.statusCode(), schedule);
                sleepBeforeRetry(schedule.delay(), spec.requestDescription());
            } catch (IOException e) {
                Duration duration = elapsedSince(startNanos);
                AiException exception = new AiException("Failed to send " + spec.requestDescription(), e);
                emitFailure(spec.operation(), spec.model(), spec.path(), spec.stream(), attempt, null, duration, exception);
                if (attempt == retryPolicy.maxAttempts()) {
                    throw exception;
                }
                RetrySchedule schedule = localRetrySchedule(attempt + 1);
                emitRetryScheduled(spec, attempt, null, schedule);
                sleepBeforeRetry(schedule.delay(), spec.requestDescription());
            } catch (InterruptedException e) {
                Duration duration = elapsedSince(startNanos);
                Thread.currentThread().interrupt();
                AiException exception = new AiException(capitalize(spec.requestDescription()) + " was interrupted", e);
                emitFailure(spec.operation(), spec.model(), spec.path(), spec.stream(), attempt, null, duration, exception);
                throw exception;
            }
        }
        throw new AiException("Failed to send " + spec.requestDescription());
    }

    public void emitSuccess(
            String operation,
            String model,
            String path,
            boolean stream,
            int attempt,
            int statusCode,
            Duration duration,
            String finishReason,
            ChatUsage usage) {
        eventListener.requestSucceeded(new AiResponseEvent(
                operation,
                model,
                baseUri,
                path,
                stream,
                attempt,
                statusCode,
                duration,
                finishReason,
                usage));
    }

    public void emitFailure(
            String operation,
            String model,
            String path,
            boolean stream,
            int attempt,
            Integer statusCode,
            Duration duration,
            RuntimeException exception) {
        eventListener.requestFailed(new AiFailureEvent(
                operation,
                model,
                baseUri,
                path,
                stream,
                attempt,
                statusCode,
                duration,
                exception.getClass().getName(),
                safeMessage(exception)));
    }

    public void emitPayloadResponse(String operation, String model, String path, boolean stream, int statusCode, String body) {
        if (!payloadDiagnosticsEnabled()) {
            return;
        }
        payloadDiagnosticsListener.responsePayload(new AiPayloadResponseEvent(
                operation,
                model,
                baseUri,
                path,
                stream,
                statusCode,
                redactionPolicy.redactJson(body)));
    }

    public void emitPayloadFailure(String operation, String model, String path, boolean stream, int statusCode, String body) {
        if (!payloadDiagnosticsEnabled()) {
            return;
        }
        payloadDiagnosticsListener.failurePayload(new AiPayloadFailureEvent(
                operation,
                model,
                baseUri,
                path,
                stream,
                statusCode,
                redactionPolicy.redactJson(body)));
    }

    public static String readBody(InputStream body) {
        try (body) {
            return new String(body.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AiException("Failed to read error response body", e);
        }
    }

    public static Duration elapsedSince(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos);
    }

    private void emitStarted(String operation, String model, String path, boolean stream, int attempt) {
        eventListener.requestStarted(new AiRequestEvent(operation, model, baseUri, path, stream, attempt));
    }

    private void emitPayloadRequest(String operation, String model, String path, boolean stream, String body) {
        if (!payloadDiagnosticsEnabled()) {
            return;
        }
        payloadDiagnosticsListener.requestPayload(new AiPayloadRequestEvent(
                operation,
                model,
                baseUri,
                path,
                stream,
                redactionPolicy.redactJson(body)));
    }

    private void emitRetriedPayloadFailure(
            String operation,
            String model,
            String path,
            boolean stream,
            int statusCode,
            Object body) {
        if (!payloadDiagnosticsEnabled()) {
            return;
        }
        if (body instanceof InputStream inputStream) {
            emitPayloadFailure(operation, model, path, stream, statusCode, readBody(inputStream));
            return;
        }
        if (body instanceof String text) {
            emitPayloadFailure(operation, model, path, stream, statusCode, text);
        }
    }

    private boolean payloadDiagnosticsEnabled() {
        return payloadDiagnosticsListener != AiPayloadDiagnosticsListener.NOOP;
    }

    private boolean shouldRetryResponse(int statusCode, int attempt) {
        return attempt < retryPolicy.maxAttempts() && retryPolicy.shouldRetryStatus(statusCode);
    }

    private RetrySchedule retrySchedule(HttpHeaders headers, int nextAttempt) {
        if (retryPolicy.respectRetryAfter()) {
            Optional<Duration> retryAfter = headers.firstValue("Retry-After")
                    .flatMap(this::parseRetryAfter);
            if (retryAfter.isPresent()) {
                Duration capped = retryAfter.get().compareTo(retryPolicy.maxRetryAfter()) > 0
                        ? retryPolicy.maxRetryAfter()
                        : retryAfter.get();
                return new RetrySchedule(capped, RetryDelaySource.RETRY_AFTER);
            }
        }
        return localRetrySchedule(nextAttempt);
    }

    private RetrySchedule localRetrySchedule(int nextAttempt) {
        Duration baseDelay = retryPolicy.delayForAttempt(nextAttempt);
        double jitterFactor = retryPolicy.jitterFactor();
        if (baseDelay.isZero() || jitterFactor == 0.0) {
            return new RetrySchedule(baseDelay, RetryDelaySource.EXPONENTIAL_BACKOFF);
        }
        // The random value is constrained internally as well as by the default
        // source so a custom test seam cannot accidentally exceed the base cap.
        double randomValue = Math.max(0.0, Math.min(Math.nextDown(1.0), random.getAsDouble()));
        double multiplier = 1.0 - jitterFactor + randomValue * jitterFactor;
        long jitteredNanos = (long) Math.floor(baseDelay.toNanos() * multiplier);
        return new RetrySchedule(Duration.ofNanos(jitteredNanos), RetryDelaySource.EXPONENTIAL_BACKOFF);
    }

    private Optional<Duration> parseRetryAfter(String rawValue) {
        String value = rawValue.trim();
        if (value.matches("[0-9]+")) {
            try {
                return Optional.of(Duration.ofSeconds(Long.parseLong(value)));
            } catch (ArithmeticException | NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        try {
            Duration delay = Duration.between(
                    clock.instant(),
                    ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
            return Optional.of(delay.isNegative() ? Duration.ZERO : delay);
        } catch (DateTimeParseException ignored) {
            return Optional.empty();
        }
    }

    private void emitRetryScheduled(
            AiHttpRequestSpec spec,
            int failedAttempt,
            Integer statusCode,
            RetrySchedule schedule) {
        eventListener.requestRetryScheduled(new AiRetryEvent(
                spec.operation(),
                spec.model(),
                baseUri,
                spec.path(),
                spec.stream(),
                failedAttempt,
                failedAttempt + 1,
                statusCode,
                schedule.delay(),
                schedule.source()));
    }

    private void sleepBeforeRetry(Duration delay, String requestDescription) {
        if (delay.isZero()) {
            return;
        }
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException(capitalize(requestDescription) + " was interrupted", e);
        }
    }

    private static void closeRetriedBody(Object body) {
        if (body instanceof InputStream inputStream) {
            try {
                inputStream.close();
            } catch (IOException e) {
                throw new AiException("Failed to close retry response body", e);
            }
        }
    }

    private static AiException retryableStatusException(String requestDescription, int statusCode) {
        return new AiException(requestDescription + " failed with retryable HTTP status " + statusCode, statusCode, null);
    }

    private static String safeMessage(RuntimeException exception) {
        if (exception instanceof AiException aiException && aiException.statusCode() != null) {
            return "HTTP status " + aiException.statusCode();
        }
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private static String capitalize(String value) {
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    @FunctionalInterface
    interface RetrySleeper {
        void sleep(Duration delay) throws InterruptedException;
    }

    private record RetrySchedule(Duration delay, RetryDelaySource source) {
    }
}
