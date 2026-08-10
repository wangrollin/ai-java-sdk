package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiCancellationTokenSource;
import io.wangrollin.ai.client.RetryPolicy;
import io.wangrollin.ai.diagnostic.AiPayloadDiagnosticsListener;
import io.wangrollin.ai.diagnostic.AiPayloadFailureEvent;
import io.wangrollin.ai.diagnostic.AiPayloadRequestEvent;
import io.wangrollin.ai.diagnostic.AiRedactionPolicy;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiDeadlineExceededException;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.event.AiEventListener;
import io.wangrollin.ai.event.AiFailureEvent;
import io.wangrollin.ai.event.AiRequestEvent;
import io.wangrollin.ai.event.AiResponseEvent;
import io.wangrollin.ai.event.AiRetryBudgetExhaustedEvent;
import io.wangrollin.ai.event.AiRetryEvent;
import io.wangrollin.ai.event.RetryDelaySource;
import io.wangrollin.ai.internal.control.AiCallControl;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiHttpExecutorTest {
    private static final URI BASE_URI = URI.create("https://example.test/v1/");
    private static final String PATH = "/chat/completions";

    @Test
    void retriesRetryableStatusesAndEmitsSafeEvents() {
        RecordingAiEventListener events = new RecordingAiEventListener();
        RecordingPayloadDiagnosticsListener diagnostics = new RecordingPayloadDiagnosticsListener();
        AiHttpExecutor executor = executor(
                new SequencedHttpClient(
                        new SimpleResponse<>(429, "{\"error\":{\"message\":\"secret limit\",\"code\":\"rate_limit\"}}"),
                        new SimpleResponse<>(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}")),
                events,
                diagnostics,
                retryPolicy(2));

        AiHttpResult<String> result = executor.send(spec(), HttpResponse.BodyHandlers.ofString());

        assertEquals(200, result.response().statusCode());
        assertEquals(2, result.attempt());
        assertEquals(2, events.started.size());
        assertEquals(1, events.failed.size());
        assertEquals("HTTP status 429", events.failed.get(0).message());
        assertEquals(1, diagnostics.requests.size());
        assertEquals(1, diagnostics.failures.size());
        assertFalse(diagnostics.failures.get(0).redactedBody().contains("secret limit"));
        assertTrue(diagnostics.failures.get(0).redactedBody().contains("rate_limit"));
    }

    @Test
    void boundedRetryBudgetStopsFailureAmplificationAndRecoversOnSuccess() {
        RecordingAiEventListener events = new RecordingAiEventListener();
        SequencedHttpClient httpClient = new SequencedHttpClient(
                new SimpleResponse<>(503, "{}"),
                new SimpleResponse<>(503, "{}"),
                new SimpleResponse<>(503, "{}"),
                new SimpleResponse<>(200, "{}"),
                new SimpleResponse<>(503, "{}"),
                new SimpleResponse<>(200, "{}"),
                new SimpleResponse<>(503, "{}"),
                new SimpleResponse<>(200, "{}"));
        AiHttpExecutor executor = executor(
                httpClient,
                events,
                new RecordingPayloadDiagnosticsListener(),
                RetryPolicy.builder()
                        .maxAttempts(3)
                        .initialDelay(Duration.ZERO)
                        .maxDelay(Duration.ZERO)
                        .retryBudgetCapacity(1)
                        .build());

        AiHttpResult<String> exhaustedDuringCall = executor.send(spec(), HttpResponse.BodyHandlers.ofString());
        AiHttpResult<String> exhaustedNextCall = executor.send(spec(), HttpResponse.BodyHandlers.ofString());
        AiHttpResult<String> recovery = executor.send(spec(), HttpResponse.BodyHandlers.ofString());
        AiHttpResult<String> transientAfterRecovery = executor.send(spec(), HttpResponse.BodyHandlers.ofString());
        AiHttpResult<String> transientAfterRetrySuccess = executor.send(spec(), HttpResponse.BodyHandlers.ofString());

        assertEquals(503, exhaustedDuringCall.response().statusCode());
        assertEquals(2, exhaustedDuringCall.attempt());
        assertEquals(503, exhaustedNextCall.response().statusCode());
        assertEquals(1, exhaustedNextCall.attempt());
        assertEquals(200, recovery.response().statusCode());
        assertEquals(1, recovery.attempt());
        assertEquals(200, transientAfterRecovery.response().statusCode());
        assertEquals(2, transientAfterRecovery.attempt());
        assertEquals(200, transientAfterRetrySuccess.response().statusCode());
        assertEquals(2, transientAfterRetrySuccess.attempt());
        assertEquals(8, httpClient.attempts());
        assertEquals(3, events.retries.size());
        assertEquals(2, events.retryBudgetExhaustions.size());
        assertEquals(List.of(2, 1), events.retryBudgetExhaustions.stream()
                .map(AiRetryBudgetExhaustedEvent::failedAttempt)
                .toList());
        assertEquals(503, events.retryBudgetExhaustions.get(0).statusCode());
    }

    @Test
    void retryBudgetAlsoBoundsRepeatedTransportFailures() {
        RecordingAiEventListener events = new RecordingAiEventListener();
        FailingHttpClient httpClient = new FailingHttpClient(new IOException("socket unavailable"));
        AiHttpExecutor executor = executor(
                httpClient,
                events,
                new RecordingPayloadDiagnosticsListener(),
                RetryPolicy.builder()
                        .maxAttempts(4)
                        .initialDelay(Duration.ZERO)
                        .maxDelay(Duration.ZERO)
                        .retryBudgetCapacity(1)
                        .build());

        assertThrows(AiException.class, () ->
                executor.send(spec(), HttpResponse.BodyHandlers.ofString()));

        assertEquals(2, httpClient.attempts());
        assertEquals(2, events.failed.size());
        assertEquals(1, events.retries.size());
        assertEquals(1, events.retryBudgetExhaustions.size());
        assertEquals(2, events.retryBudgetExhaustions.get(0).failedAttempt());
        assertNull(events.retryBudgetExhaustions.get(0).statusCode());
    }

    @Test
    void closesRetryInputStreamBodies() {
        CloseTrackingInputStream retryBody = new CloseTrackingInputStream("{\"error\":{\"message\":\"retry\"}}");
        AiHttpExecutor executor = executor(
                new SequencedHttpClient(
                        new SimpleResponse<>(503, retryBody),
                        new SimpleResponse<>(200, new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8)))),
                new RecordingAiEventListener(),
                new RecordingPayloadDiagnosticsListener(),
                retryPolicy(2));

        AiHttpResult<ByteArrayInputStream> result = executor.send(spec(), responseInfo -> HttpResponse.BodySubscribers.mapping(
                HttpResponse.BodySubscribers.ofInputStream(),
                input -> {
                    try {
                        return new ByteArrayInputStream(input.readAllBytes());
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                }));

        assertEquals(200, result.response().statusCode());
        assertTrue(retryBody.closed());
    }

    @Test
    void emitsFailureForTransportErrorAndStopsAtAttemptLimit() {
        RecordingAiEventListener events = new RecordingAiEventListener();
        IOException failure = new IOException("socket unavailable");
        AiHttpExecutor executor = executor(
                new FailingHttpClient(failure),
                events,
                new RecordingPayloadDiagnosticsListener(),
                retryPolicy(1));

        AiException exception = assertThrows(AiException.class, () ->
                executor.send(spec(), HttpResponse.BodyHandlers.ofString()));

        assertTrue(exception.getMessage().contains("Failed to send chat request"));
        assertSame(failure, exception.getCause());
        assertEquals(1, events.started.size());
        assertEquals(1, events.failed.size());
        assertEquals(AiException.class.getName(), events.failed.get(0).exceptionType());
        assertTrue(events.retryBudgetExhaustions.isEmpty());
    }

    @Test
    void honorsAndCapsRetryAfterDeltaSecondsBeforeNextAttempt() {
        RecordingAiEventListener events = new RecordingAiEventListener();
        List<Duration> sleeps = new ArrayList<>();
        AiHttpExecutor executor = executor(
                new SequencedHttpClient(
                        responseWithRetryAfter(429, "{}", "120"),
                        new SimpleResponse<>(200, "{}")),
                events,
                RetryPolicy.builder()
                        .maxAttempts(2)
                        .initialDelay(Duration.ofMillis(100))
                        .maxDelay(Duration.ofSeconds(2))
                        .maxRetryAfter(Duration.ofSeconds(60))
                        .build(),
                Clock.systemUTC(),
                () -> 0.5,
                sleeps::add);

        executor.send(spec(), HttpResponse.BodyHandlers.ofString());

        assertEquals(List.of(Duration.ofSeconds(60)), sleeps);
        assertEquals(1, events.retries.size());
        assertEquals(RetryDelaySource.RETRY_AFTER, events.retries.get(0).delaySource());
        assertEquals(Duration.ofSeconds(60), events.retries.get(0).delay());
        assertEquals(List.of("started:1", "failed:1", "retry:2", "started:2"), events.order);
    }

    @Test
    void parsesRetryAfterDateRelativeToInjectedClock() {
        Instant now = Instant.parse("2026-07-25T12:00:00Z");
        List<Duration> sleeps = new ArrayList<>();
        AiHttpExecutor executor = executor(
                new SequencedHttpClient(
                        responseWithRetryAfter(503, "{}", "Sat, 25 Jul 2026 12:00:30 GMT"),
                        new SimpleResponse<>(200, "{}")),
                new RecordingAiEventListener(),
                RetryPolicy.builder().maxAttempts(2).build(),
                Clock.fixed(now, ZoneOffset.UTC),
                () -> 0.5,
                sleeps::add);

        executor.send(spec(), HttpResponse.BodyHandlers.ofString());

        assertEquals(List.of(Duration.ofSeconds(30)), sleeps);
    }

    @Test
    void invalidRetryAfterFallsBackToJitteredLocalBackoff() {
        RecordingAiEventListener events = new RecordingAiEventListener();
        List<Duration> sleeps = new ArrayList<>();
        AiHttpExecutor executor = executor(
                new SequencedHttpClient(
                        responseWithRetryAfter(503, "{}", "not-a-delay"),
                        new SimpleResponse<>(200, "{}")),
                events,
                RetryPolicy.builder()
                        .maxAttempts(2)
                        .initialDelay(Duration.ofMillis(200))
                        .maxDelay(Duration.ofSeconds(2))
                        .jitterFactor(1.0)
                        .build(),
                Clock.systemUTC(),
                () -> 0.25,
                sleeps::add);

        executor.send(spec(), HttpResponse.BodyHandlers.ofString());

        assertEquals(List.of(Duration.ofMillis(50)), sleeps);
        assertEquals(RetryDelaySource.EXPONENTIAL_BACKOFF, events.retries.get(0).delaySource());
    }

    @Test
    void interruptedRetryDelayRestoresInterruptAndStopsBeforeNextAttempt() {
        RecordingAiEventListener events = new RecordingAiEventListener();
        AiHttpExecutor executor = executor(
                new SequencedHttpClient(new SimpleResponse<>(503, "{}")),
                events,
                RetryPolicy.builder()
                        .maxAttempts(2)
                        .initialDelay(Duration.ofMillis(1))
                        .maxDelay(Duration.ofMillis(1))
                        .build(),
                Clock.systemUTC(),
                () -> 0.5,
                delay -> {
                    throw new InterruptedException("test interruption");
                });

        try {
            AiException exception = assertThrows(AiException.class, () ->
                    executor.send(spec(), HttpResponse.BodyHandlers.ofString()));

            assertTrue(exception.getMessage().contains("Chat request was interrupted"));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(1, events.started.size());
            assertEquals(1, events.retries.size());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void rejectsPreCancelledCallBeforeStartingHttpAttempt() {
        PendingHttpClient httpClient = new PendingHttpClient();
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        cancellation.cancel();
        AiCallOptions options = AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build();
        RecordingAiEventListener events = new RecordingAiEventListener();
        AiHttpExecutor executor = executor(
                httpClient,
                events,
                new RecordingPayloadDiagnosticsListener(),
                RetryPolicy.none());

        try (AiCallControl control = AiCallControl.start(options)) {
            assertThrows(AiCallCancelledException.class, () ->
                    executor.send(spec(), HttpResponse.BodyHandlers.ofString(), control));
        }

        assertEquals(0, httpClient.attempts());
        assertTrue(events.started.isEmpty());
    }

    @Test
    void cancelsInFlightHttpFutureAndEmitsSafeFailure() throws Exception {
        PendingHttpClient httpClient = new PendingHttpClient();
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        RecordingAiEventListener events = new RecordingAiEventListener();
        AiHttpExecutor executor = executor(
                httpClient,
                events,
                new RecordingPayloadDiagnosticsListener(),
                RetryPolicy.none());
        AiCallOptions options = AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build();
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try (AiCallControl control = AiCallControl.start(options)) {
            Future<AiHttpResult<String>> result = worker.submit(() ->
                    executor.send(spec(), HttpResponse.BodyHandlers.ofString(), control));
            assertTrue(httpClient.awaitStarted());

            assertTrue(cancellation.cancel());
            ExecutionException failure = assertThrows(ExecutionException.class, result::get);

            assertTrue(failure.getCause() instanceof AiCallCancelledException);
            assertTrue(httpClient.future().isCancelled());
            assertEquals(AiCallCancelledException.class.getName(), events.failed.get(0).exceptionType());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void totalTimeoutCancelsInFlightHttpFuture() {
        PendingHttpClient httpClient = new PendingHttpClient();
        RecordingAiEventListener events = new RecordingAiEventListener();
        AiHttpExecutor executor = executor(
                httpClient,
                events,
                new RecordingPayloadDiagnosticsListener(),
                RetryPolicy.none());
        AiCallOptions options = AiCallOptions.builder()
                .totalTimeout(Duration.ofMillis(100))
                .build();

        try (AiCallControl control = AiCallControl.start(options)) {
            assertThrows(AiDeadlineExceededException.class, () ->
                    executor.send(spec(), HttpResponse.BodyHandlers.ofString(), control));
        }

        assertTrue(httpClient.future().isCancelled());
        assertEquals(AiDeadlineExceededException.class.getName(), events.failed.get(0).exceptionType());
    }

    @Test
    void closesCompletedStreamingBodyWhenCancellationWinsBeforeAttemptReturns() {
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        CloseTrackingInputStream body = new CloseTrackingInputStream("stream body");
        AiHttpExecutor executor = executor(
                new CancellingCompletedHttpClient(new SimpleResponse<>(200, body), cancellation),
                new RecordingAiEventListener(),
                new RecordingPayloadDiagnosticsListener(),
                RetryPolicy.none());
        AiCallOptions options = AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build();

        try (AiCallControl control = AiCallControl.start(options)) {
            assertThrows(AiCallCancelledException.class, () ->
                    executor.send(spec(), HttpResponse.BodyHandlers.ofInputStream(), control));
        }

        assertTrue(body.closed());
    }

    @Test
    void totalTimeoutStopsRetryWaitBeforeAnotherAttempt() {
        SequencedHttpClient httpClient = new SequencedHttpClient(
                new SimpleResponse<>(503, "{}"),
                new SimpleResponse<>(200, "{}"));
        AiHttpExecutor executor = executor(
                httpClient,
                new RecordingAiEventListener(),
                new RecordingPayloadDiagnosticsListener(),
                RetryPolicy.builder()
                        .maxAttempts(2)
                        .initialDelay(Duration.ofSeconds(5))
                        .maxDelay(Duration.ofSeconds(5))
                        .build());
        AiCallOptions options = AiCallOptions.builder()
                .totalTimeout(Duration.ofMillis(100))
                .build();

        try (AiCallControl control = AiCallControl.start(options)) {
            assertThrows(AiDeadlineExceededException.class, () ->
                    executor.send(spec(), HttpResponse.BodyHandlers.ofString(), control));
        }

        assertEquals(1, httpClient.attempts());
    }

    @Test
    void cancellationWakesRetryWaitBeforeAnotherAttempt() throws Exception {
        SequencedHttpClient httpClient = new SequencedHttpClient(
                new SimpleResponse<>(503, "{}"),
                new SimpleResponse<>(200, "{}"));
        RecordingAiEventListener events = new RecordingAiEventListener();
        AiHttpExecutor executor = executor(
                httpClient,
                events,
                new RecordingPayloadDiagnosticsListener(),
                RetryPolicy.builder()
                        .maxAttempts(2)
                        .initialDelay(Duration.ofSeconds(5))
                        .maxDelay(Duration.ofSeconds(5))
                        .build());
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        AiCallOptions options = AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build();
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try (AiCallControl control = AiCallControl.start(options)) {
            Future<AiHttpResult<String>> result = worker.submit(() ->
                    executor.send(spec(), HttpResponse.BodyHandlers.ofString(), control));
            assertTrue(events.awaitRetryScheduled());

            cancellation.cancel();
            ExecutionException failure = assertThrows(ExecutionException.class, result::get);

            assertTrue(failure.getCause() instanceof AiCallCancelledException);
            assertEquals(1, httpClient.attempts());
        } finally {
            worker.shutdownNow();
        }
    }

    private static AiHttpExecutor executor(
            HttpClient httpClient,
            AiEventListener eventListener,
            AiPayloadDiagnosticsListener diagnosticsListener,
            RetryPolicy retryPolicy) {
        return new AiHttpExecutor(
                httpClient,
                retryPolicy,
                eventListener,
                diagnosticsListener,
                AiRedactionPolicy.defaultPolicy(),
                BASE_URI);
    }

    private static AiHttpExecutor executor(
            HttpClient httpClient,
            RecordingAiEventListener eventListener,
            RetryPolicy retryPolicy,
            Clock clock,
            java.util.function.DoubleSupplier random,
            AiHttpExecutor.RetrySleeper sleeper) {
        return new AiHttpExecutor(
                httpClient,
                retryPolicy,
                eventListener,
                AiPayloadDiagnosticsListener.NOOP,
                AiRedactionPolicy.defaultPolicy(),
                BASE_URI,
                clock,
                random,
                sleeper);
    }

    private static RetryPolicy retryPolicy(int maxAttempts) {
        return RetryPolicy.builder()
                .maxAttempts(maxAttempts)
                .initialDelay(Duration.ZERO)
                .maxDelay(Duration.ZERO)
                .retryableStatusCodes(Set.of(429, 500, 502, 503, 504))
                .build();
    }

    private static AiHttpRequestSpec spec() {
        HttpRequest request = HttpRequest.newBuilder(BASE_URI.resolve("chat/completions"))
                .POST(HttpRequest.BodyPublishers.ofString("{\"messages\":[{\"content\":\"secret prompt\"}]}"))
                .build();
        return new AiHttpRequestSpec(
                request,
                "chat request",
                "chat",
                "test-model",
                PATH,
                false,
                "{\"messages\":[{\"content\":\"secret prompt\"}]}");
    }

    private static <T> SimpleResponse<T> responseWithRetryAfter(int statusCode, T body, String retryAfter) {
        return new SimpleResponse<>(statusCode, body, HttpHeaders.of(
                Map.of("Retry-After", List.of(retryAfter)),
                (name, value) -> true));
    }

    private static final class RecordingAiEventListener implements AiEventListener {
        private final List<AiRequestEvent> started = new ArrayList<>();
        private final List<AiResponseEvent> succeeded = new ArrayList<>();
        private final List<AiFailureEvent> failed = new ArrayList<>();
        private final List<AiRetryEvent> retries = new ArrayList<>();
        private final List<AiRetryBudgetExhaustedEvent> retryBudgetExhaustions = new ArrayList<>();
        private final List<String> order = new ArrayList<>();
        private final CountDownLatch retryScheduled = new CountDownLatch(1);

        @Override
        public void requestStarted(AiRequestEvent event) {
            started.add(event);
            order.add("started:" + event.attempt());
        }

        @Override
        public void requestSucceeded(AiResponseEvent event) {
            succeeded.add(event);
        }

        @Override
        public void requestFailed(AiFailureEvent event) {
            failed.add(event);
            order.add("failed:" + event.attempt());
        }

        @Override
        public void requestRetryScheduled(AiRetryEvent event) {
            retries.add(event);
            order.add("retry:" + event.nextAttempt());
            retryScheduled.countDown();
        }

        @Override
        public void retryBudgetExhausted(AiRetryBudgetExhaustedEvent event) {
            retryBudgetExhaustions.add(event);
            order.add("retry-budget-exhausted:" + event.failedAttempt());
        }

        private boolean awaitRetryScheduled() throws InterruptedException {
            return retryScheduled.await(2, TimeUnit.SECONDS);
        }
    }

    private static final class RecordingPayloadDiagnosticsListener implements AiPayloadDiagnosticsListener {
        private final List<AiPayloadRequestEvent> requests = new ArrayList<>();
        private final List<AiPayloadFailureEvent> failures = new ArrayList<>();

        @Override
        public void requestPayload(AiPayloadRequestEvent event) {
            requests.add(event);
        }

        @Override
        public void failurePayload(AiPayloadFailureEvent event) {
            failures.add(event);
        }
    }

    private static final class SequencedHttpClient extends BaseHttpClient {
        private final List<HttpResponse<?>> responses;
        private int index;

        private SequencedHttpClient(HttpResponse<?>... responses) {
            this.responses = List.of(responses);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            return (HttpResponse<T>) responses.get(index++);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler) {
            return CompletableFuture.completedFuture((HttpResponse<T>) responses.get(index++));
        }

        private int attempts() {
            return index;
        }
    }

    private static final class PendingHttpClient extends BaseHttpClient {
        private final CompletableFuture<HttpResponse<String>> response = new CompletableFuture<>();
        private final CountDownLatch started = new CountDownLatch(1);
        private int attempts;

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler) {
            attempts++;
            started.countDown();
            return (CompletableFuture<HttpResponse<T>>) (CompletableFuture<?>) response;
        }

        private boolean awaitStarted() throws InterruptedException {
            return started.await(2, TimeUnit.SECONDS);
        }

        private int attempts() {
            return attempts;
        }

        private CompletableFuture<HttpResponse<String>> future() {
            return response;
        }
    }

    private static final class CancellingCompletedHttpClient extends BaseHttpClient {
        private final HttpResponse<?> response;
        private final AiCancellationTokenSource cancellation;

        private CancellingCompletedHttpClient(
                HttpResponse<?> response,
                AiCancellationTokenSource cancellation) {
            this.response = response;
            this.cancellation = cancellation;
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler) {
            CompletableFuture<HttpResponse<T>> completed = new CompletableFuture<>() {
                @Override
                public HttpResponse<T> get() throws InterruptedException, ExecutionException {
                    HttpResponse<T> value = super.get();
                    // Deterministically place cancellation after future
                    // completion but before sendAttempt can return the body.
                    cancellation.cancel();
                    return value;
                }
            };
            completed.complete((HttpResponse<T>) response);
            return completed;
        }
    }

    private static final class FailingHttpClient extends BaseHttpClient {
        private final IOException failure;
        private int attempts;

        private FailingHttpClient(IOException failure) {
            this.failure = failure;
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler)
                throws IOException {
            throw failure;
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler) {
            attempts++;
            return CompletableFuture.failedFuture(failure);
        }

        private int attempts() {
            return attempts;
        }
    }

    private abstract static class BaseHttpClient extends HttpClient {
        @Override
        public Optional<CookieHandler> cookieHandler() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return Optional.empty();
        }

        @Override
        public Redirect followRedirects() {
            return Redirect.NEVER;
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return Optional.empty();
        }

        @Override
        public SSLContext sslContext() {
            return null;
        }

        @Override
        public SSLParameters sslParameters() {
            return null;
        }

        @Override
        public Optional<Authenticator> authenticator() {
            return Optional.empty();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }

        @Override
        public Optional<Executor> executor() {
            return Optional.empty();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler,
                HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            throw new UnsupportedOperationException();
        }
    }

    private record SimpleResponse<T>(int statusCode, T body, HttpHeaders headers) implements HttpResponse<T> {
        private SimpleResponse(int statusCode, T body) {
            this(statusCode, body, HttpHeaders.of(Map.of(), (name, value) -> true));
        }

        @Override
        public HttpRequest request() {
            return null;
        }

        @Override
        public Optional<HttpResponse<T>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return BASE_URI;
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }
    }

    private static final class CloseTrackingInputStream extends ByteArrayInputStream {
        private boolean closed;

        private CloseTrackingInputStream(String value) {
            super(value.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }

        private boolean closed() {
            return closed;
        }
    }
}
