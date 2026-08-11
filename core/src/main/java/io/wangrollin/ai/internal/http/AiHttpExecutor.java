package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.chat.ChatUsage;
import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.RetryPolicy;
import io.wangrollin.ai.diagnostic.AiPayloadDiagnosticsListener;
import io.wangrollin.ai.diagnostic.AiPayloadFailureEvent;
import io.wangrollin.ai.diagnostic.AiPayloadRequestEvent;
import io.wangrollin.ai.diagnostic.AiPayloadResponseEvent;
import io.wangrollin.ai.diagnostic.AiRedactionPolicy;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiDeadlineExceededException;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.error.AiResponseTooLargeException;
import io.wangrollin.ai.event.AiEventListener;
import io.wangrollin.ai.event.AiFailureEvent;
import io.wangrollin.ai.event.AiRequestEvent;
import io.wangrollin.ai.event.AiResponseEvent;
import io.wangrollin.ai.event.AiRetryBudgetExhaustedEvent;
import io.wangrollin.ai.event.AiRetryEvent;
import io.wangrollin.ai.event.RetryDelaySource;
import io.wangrollin.ai.internal.control.AiCallControl;
import io.wangrollin.ai.internal.control.AiCircuitBreaker;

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
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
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
    private final AiRetryBudget retryBudget;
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
                null);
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
        // Runtime budget state belongs to this executor so clients that reuse
        // one immutable RetryPolicy do not accidentally share pressure limits.
        this.retryBudget = AiRetryBudget.from(retryPolicy);
        this.eventListener = Objects.requireNonNull(eventListener, "eventListener must not be null");
        this.payloadDiagnosticsListener = Objects.requireNonNull(
                payloadDiagnosticsListener,
                "payloadDiagnosticsListener must not be null");
        this.redactionPolicy = Objects.requireNonNull(redactionPolicy, "redactionPolicy must not be null");
        this.baseUri = Objects.requireNonNull(baseUri, "baseUri must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.random = Objects.requireNonNull(random, "random must not be null");
        // A null test seam selects the production control-aware wait. Focused
        // retry tests inject a recorder to avoid real backoff delays.
        this.sleeper = sleeper;
    }

    public <T> AiHttpResult<T> send(AiHttpRequestSpec spec, HttpResponse.BodyHandler<T> bodyHandler) {
        try (AiCallControl control = AiCallControl.start(AiCallOptions.none())) {
            return send(spec, bodyHandler, control);
        }
    }

    /**
     * Sends an HTTP operation while sharing its call-level lifetime with retry
     * and streaming layers.
     *
     * @param spec safe request metadata and HTTP request
     * @param bodyHandler response body handler
     * @param control active call control
     * @param <T> response body type
     * @return response, attempt, and final-attempt duration
     */
    public <T> AiHttpResult<T> send(
            AiHttpRequestSpec spec,
            HttpResponse.BodyHandler<T> bodyHandler,
            AiCallControl control) {
        return send(spec, bodyHandler, control, AiCircuitBreaker.untrackedPermit());
    }

    /**
     * Sends an operation admitted by the owning client's circuit breaker.
     * The permit is revalidated after local queueing and observes only the
     * final response or transport failure after retry handling completes.
     */
    public <T> AiHttpResult<T> send(
            AiHttpRequestSpec spec,
            HttpResponse.BodyHandler<T> bodyHandler,
            AiCallControl control,
            AiCircuitBreaker.Permit circuitPermit) {
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(bodyHandler, "bodyHandler must not be null");
        Objects.requireNonNull(control, "control must not be null");
        Objects.requireNonNull(circuitPermit, "circuitPermit must not be null");
        String requestDescription = capitalize(spec.requestDescription());
        control.throwIfStopped(requestDescription);
        circuitPermit.ensureAdmitted();
        emitPayloadRequest(spec.operation(), spec.model(), spec.path(), spec.stream(), spec.payloadBody());
        for (int attempt = 1; attempt <= retryPolicy.maxAttempts(); attempt++) {
            control.throwIfStopped(requestDescription);
            emitStarted(spec.operation(), spec.model(), spec.path(), spec.stream(), attempt);
            long startNanos = System.nanoTime();
            try {
                HttpResponse<T> response = sendAttempt(spec, bodyHandler, control, requestDescription);
                Duration duration = elapsedSince(startNanos);
                if (!shouldRetryResponse(response.statusCode(), attempt)) {
                    restoreRetryBudgetAfterSuccess(response.statusCode());
                    circuitPermit.recordResponse(response.statusCode());
                    return new AiHttpResult<>(response, attempt, duration);
                }
                if (!retryBudget.tryConsume()) {
                    // Preserve the provider response as the terminal result.
                    // The adapter can still parse its bounded error payload,
                    // while only the safe exhaustion signal is emitted: no
                    // retry-scheduled event, delay, or extra request is created.
                    emitRetryBudgetExhausted(spec, attempt, response.statusCode());
                    restoreRetryBudgetAfterSuccess(response.statusCode());
                    circuitPermit.recordResponse(response.statusCode());
                    return new AiHttpResult<>(response, attempt, duration);
                }
                boolean retryReady = false;
                try {
                    emitRetriedPayloadFailure(
                            spec.operation(),
                            spec.model(),
                            spec.path(),
                            spec.stream(),
                            response.statusCode(),
                            response.body(),
                            control,
                            requestDescription);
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
                    sleepBeforeRetry(schedule.delay(), requestDescription, control);
                    retryReady = true;
                } finally {
                    if (!retryReady) {
                        // A cancellation, deadline, listener failure, or body
                        // cleanup error created no retry pressure, so return
                        // the reservation for another logical call.
                        retryBudget.restore();
                    }
                }
            } catch (AiCallCancelledException | AiDeadlineExceededException e) {
                Duration duration = elapsedSince(startNanos);
                emitFailure(spec.operation(), spec.model(), spec.path(), spec.stream(), attempt, null, duration, e);
                throw e;
            } catch (AiResponseTooLargeException e) {
                Duration duration = elapsedSince(startNanos);
                emitFailure(
                        spec.operation(), spec.model(), spec.path(), spec.stream(), attempt,
                        e.statusCode(), duration, e);
                // Local response-size failures are deterministic for this
                // response and must not be treated as retryable I/O failures.
                throw e;
            } catch (IOException e) {
                Duration duration = elapsedSince(startNanos);
                AiException exception = new AiException("Failed to send " + spec.requestDescription(), e);
                emitFailure(spec.operation(), spec.model(), spec.path(), spec.stream(), attempt, null, duration, exception);
                if (attempt == retryPolicy.maxAttempts()) {
                    circuitPermit.recordTransportFailure();
                    throw exception;
                }
                if (!retryBudget.tryConsume()) {
                    emitRetryBudgetExhausted(spec, attempt, null);
                    circuitPermit.recordTransportFailure();
                    throw exception;
                }
                boolean retryReady = false;
                try {
                    RetrySchedule schedule = localRetrySchedule(attempt + 1);
                    emitRetryScheduled(spec, attempt, null, schedule);
                    sleepBeforeRetry(schedule.delay(), requestDescription, control);
                    retryReady = true;
                } catch (AiCallCancelledException | AiDeadlineExceededException stopped) {
                    emitFailure(
                            spec.operation(),
                            spec.model(),
                            spec.path(),
                            spec.stream(),
                            attempt,
                            null,
                            elapsedSince(startNanos),
                            stopped);
                    throw stopped;
                } finally {
                    if (!retryReady) {
                        retryBudget.restore();
                    }
                }
            } catch (InterruptedException e) {
                Duration duration = elapsedSince(startNanos);
                Thread.currentThread().interrupt();
                AiException exception = new AiException(requestDescription + " was interrupted", e);
                emitFailure(spec.operation(), spec.model(), spec.path(), spec.stream(), attempt, null, duration, exception);
                throw exception;
            }
        }
        throw new AiException("Failed to send " + spec.requestDescription());
    }

    private <T> HttpResponse<T> sendAttempt(
            AiHttpRequestSpec spec,
            HttpResponse.BodyHandler<T> bodyHandler,
            AiCallControl control,
            String requestDescription) throws IOException, InterruptedException {
        var future = httpClient.sendAsync(spec.request(), bodyHandler);
        try (AiCallControl.Registration ignored = control.onTermination(() -> future.cancel(true))) {
            try {
                HttpResponse<T> response = future.get();
                try {
                    control.throwIfStopped(requestDescription);
                } catch (AiCallCancelledException | AiDeadlineExceededException stopped) {
                    // A streaming future can complete with an InputStream just
                    // before cancellation wins. Cancelling an already-complete
                    // future cannot release that body, so close it here before
                    // the response reference leaves this stack frame.
                    closeBodyQuietly(response.body());
                    throw stopped;
                }
                return response;
            } catch (CancellationException e) {
                AiException stopped = control.failure(requestDescription, e);
                if (stopped != null) {
                    throw stopped;
                }
                throw new IOException("HTTP request future was cancelled", e);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                AiResponseTooLargeException sizeFailure = findSizeFailure(cause);
                if (sizeFailure != null) {
                    throw sizeFailure;
                }
                if (cause instanceof IOException ioException) {
                    throw ioException;
                }
                if (cause instanceof InterruptedException interruptedException) {
                    throw interruptedException;
                }
                throw new IOException("HTTP request failed", cause);
            } catch (InterruptedException e) {
                // HttpClient.send() stops its exchange when the waiting thread
                // is interrupted. Preserve that resource behavior after moving
                // to sendAsync() for cooperative call cancellation.
                future.cancel(true);
                throw e;
            }
        }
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
            Object body,
            AiCallControl control,
            String requestDescription) {
        if (!payloadDiagnosticsEnabled()) {
            return;
        }
        if (body instanceof InputStream inputStream) {
            try (AiCallControl.Registration ignored = control.onTermination(() -> closeQuietly(inputStream))) {
                try {
                    emitPayloadFailure(operation, model, path, stream, statusCode, readBody(inputStream));
                } catch (AiResponseTooLargeException ignoredTooLarge) {
                    // Diagnostics must never force buffering past the configured
                    // limit or prevent an otherwise valid status-based retry.
                } catch (AiException failure) {
                    AiException stopped = control.failure(requestDescription, failure);
                    if (stopped != null) {
                        throw stopped;
                    }
                    throw failure;
                }
            }
            return;
        }
        if (body instanceof String text) {
            emitPayloadFailure(operation, model, path, stream, statusCode, text);
        }
    }

    private boolean payloadDiagnosticsEnabled() {
        return payloadDiagnosticsListener != AiPayloadDiagnosticsListener.NOOP;
    }

    private static AiResponseTooLargeException findSizeFailure(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof AiResponseTooLargeException sizeFailure) {
                return sizeFailure;
            }
            current = current.getCause();
        }
        return null;
    }

    private boolean shouldRetryResponse(int statusCode, int attempt) {
        return attempt < retryPolicy.maxAttempts() && retryPolicy.shouldRetryStatus(statusCode);
    }

    private void restoreRetryBudgetAfterSuccess(int statusCode) {
        if (statusCode >= 200 && statusCode < 300) {
            retryBudget.restore();
        }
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

    private void emitRetryBudgetExhausted(
            AiHttpRequestSpec spec,
            int failedAttempt,
            Integer statusCode) {
        eventListener.retryBudgetExhausted(new AiRetryBudgetExhaustedEvent(
                spec.operation(),
                spec.stream(),
                failedAttempt,
                statusCode));
    }

    private void sleepBeforeRetry(
            Duration delay,
            String requestDescription,
            AiCallControl control) {
        try {
            if (sleeper == null) {
                control.await(delay, requestDescription);
            } else {
                sleeper.sleep(delay);
                control.throwIfStopped(requestDescription);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException(requestDescription + " was interrupted", e);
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

    private static void closeQuietly(InputStream inputStream) {
        try {
            inputStream.close();
        } catch (IOException | RuntimeException ignored) {
            // The call-control failure remains the primary signal. Cleanup
            // errors from a response body must not replace it.
        }
    }

    private static void closeBodyQuietly(Object body) {
        if (body instanceof InputStream inputStream) {
            closeQuietly(inputStream);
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
