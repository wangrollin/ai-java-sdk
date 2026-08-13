package io.wangrollin.ai.client;

import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatResponse;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.chat.ChatUsage;
import io.wangrollin.ai.diagnostic.AiPayloadDiagnosticsListener;
import io.wangrollin.ai.diagnostic.AiRedactionPolicy;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.embedding.EmbeddingResult;
import io.wangrollin.ai.embedding.EmbeddingUsage;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiDeadlineExceededException;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.event.AiEventListener;
import io.wangrollin.ai.internal.control.AiCallControl;
import io.wangrollin.ai.internal.control.AiCircuitBreaker;
import io.wangrollin.ai.internal.control.AiConcurrencyLimiter;
import io.wangrollin.ai.internal.control.AiControlledInputStream;
import io.wangrollin.ai.internal.control.AiLogicalCall;
import io.wangrollin.ai.internal.control.AiOutputLimit;
import io.wangrollin.ai.internal.http.AiHttpExecutor;
import io.wangrollin.ai.internal.http.AiHttpRequestFactory;
import io.wangrollin.ai.internal.http.AiHttpRequestSpec;
import io.wangrollin.ai.internal.http.AiHttpResult;
import io.wangrollin.ai.internal.http.AiResponseBodyHandlers;
import io.wangrollin.ai.internal.provider.AiProviderAdapter;
import io.wangrollin.ai.internal.provider.ProviderRequestSpec;
import io.wangrollin.ai.internal.provider.ProviderResponseSupport;
import io.wangrollin.ai.internal.sse.SseEventReader;
import io.wangrollin.ai.response.ResponseRequest;
import io.wangrollin.ai.response.ResponseResult;
import io.wangrollin.ai.response.ResponseStream;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * HTTP implementation of {@link AiChatClient}.
 *
 * <p>The client owns HTTP request construction, retry handling, streaming
 * response parsing, and safe lifecycle event emission. Provider-specific JSON
 * details stay inside an internal provider adapter so application code can
 * depend on the smaller {@link AiChatClient} contract where possible.
 */
public final class AiClient implements AiChatClient, AiResponseClient, AiEmbeddingClient {
    /** Default OpenAI-compatible API base URL. */
    public static final String DEFAULT_BASE_URL = "https://api.openai.com/v1";

    /** Default request and connection timeout. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    /** Default maximum serialized UTF-8 request body size. */
    public static final int DEFAULT_MAX_REQUEST_BYTES = 16 * 1024 * 1024;

    /** Default maximum body size for responses buffered for JSON parsing. */
    public static final int DEFAULT_MAX_BUFFERED_RESPONSE_BYTES = 16 * 1024 * 1024;

    /** Default maximum field bytes accepted in one server-sent event. */
    public static final int DEFAULT_MAX_STREAM_EVENT_BYTES = SseEventReader.DEFAULT_MAX_EVENT_BYTES;

    /** Default maximum cumulative generated output size for one logical call. */
    public static final int DEFAULT_MAX_OUTPUT_BYTES = 16 * 1024 * 1024;

    private final String defaultModel;
    private final String defaultEmbeddingModel;
    private final AiProviderAdapter providerAdapter;
    private final AiHttpExecutor httpExecutor;
    private final AiHttpRequestFactory requestFactory;
    private final AiCircuitBreaker circuitBreaker;
    private final AiConcurrencyLimiter concurrencyLimiter;
    private final AiEventListener eventListener;
    private final int maxStreamEventBytes;
    private final int maxOutputBytes;
    private final HttpResponse.BodyHandler<String> bufferedResponseHandler;
    private final HttpResponse.BodyHandler<InputStream> streamingResponseHandler;

    private AiClient(Builder builder) {
        String apiKey = AiClientConfiguration.requireText(builder.apiKey, "apiKey");
        AiProviderPreset providerPreset = builder.providerPreset == null ? AiProviderPreset.OPENAI : builder.providerPreset;
        URI baseUri = AiClientConfiguration.normalizeBaseUri(builder.baseUrl);
        this.defaultModel = AiClientConfiguration.requireText(builder.defaultModel, "defaultModel");
        this.defaultEmbeddingModel = builder.defaultEmbeddingModel == null
                ? this.defaultModel
                : AiClientConfiguration.requireText(builder.defaultEmbeddingModel, "defaultEmbeddingModel");
        Duration timeout = AiClientConfiguration.positiveDuration(builder.timeout, DEFAULT_TIMEOUT, "timeout");
        int maxRequestBytes = AiClientConfiguration.positiveInt(
                builder.maxRequestBytes, DEFAULT_MAX_REQUEST_BYTES, "maxRequestBytes");
        int maxBufferedResponseBytes = AiClientConfiguration.positiveInt(
                builder.maxBufferedResponseBytes, DEFAULT_MAX_BUFFERED_RESPONSE_BYTES, "maxBufferedResponseBytes");
        this.maxStreamEventBytes = AiClientConfiguration.positiveInt(
                builder.maxStreamEventBytes, DEFAULT_MAX_STREAM_EVENT_BYTES, "maxStreamEventBytes");
        this.maxOutputBytes = AiClientConfiguration.positiveInt(
                builder.maxOutputBytes, DEFAULT_MAX_OUTPUT_BYTES, "maxOutputBytes");
        this.bufferedResponseHandler = AiResponseBodyHandlers.limitedString(maxBufferedResponseBytes);
        this.streamingResponseHandler = AiResponseBodyHandlers.streaming(maxBufferedResponseBytes);
        this.requestFactory = new AiHttpRequestFactory(apiKey, baseUri, timeout, maxRequestBytes);
        this.providerAdapter = AiClientConfiguration.providerAdapter(
                builder.provider == null ? providerPreset.provider() : builder.provider);
        this.concurrencyLimiter = AiConcurrencyLimiter.configured(builder.maxConcurrentCalls, builder.maxQueuedCalls);
        RetryPolicy retryPolicy = builder.retryPolicy == null ? RetryPolicy.none() : builder.retryPolicy;
        this.eventListener = builder.eventListener == null ? AiEventListener.NOOP : builder.eventListener;
        this.circuitBreaker = AiCircuitBreaker.configured(builder.circuitBreakerPolicy, eventListener);
        AiPayloadDiagnosticsListener payloadDiagnosticsListener = builder.payloadDiagnosticsListener == null
                ? AiPayloadDiagnosticsListener.NOOP
                : builder.payloadDiagnosticsListener;
        AiRedactionPolicy redactionPolicy = builder.redactionPolicy == null
                ? AiRedactionPolicy.defaultPolicy()
                : builder.redactionPolicy;
        HttpClient httpClient = builder.httpClient == null
                ? HttpClient.newBuilder().connectTimeout(timeout).build()
                : builder.httpClient;
        this.httpExecutor = new AiHttpExecutor(
                httpClient,
                retryPolicy,
                eventListener,
                payloadDiagnosticsListener,
                redactionPolicy,
                baseUri);
    }

    /**
     * Starts building an HTTP AI client.
     *
     * @return client builder
     */
    public static Builder builder() {
        return new Builder();
    }

    @Override
    public EmbeddingResult embed(EmbeddingRequest request) {
        return embed(request, AiCallOptions.none());
    }

    @Override
    public EmbeddingResult embed(EmbeddingRequest request, AiCallOptions options) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(options, "options must not be null");
        try (AiLogicalCall call = AiLogicalCall.start(
                        eventListener, "embeddings", false, "Embedding request");
                AiCallControl control = call.control(AiCallControl.start(options));
                AiCircuitBreaker.Permit circuitPermit = call.protect(circuitBreaker);
                AiConcurrencyLimiter.Permit ignored = call.acquire(concurrencyLimiter)) {
            control.throwIfStopped("Embedding request");
            circuitPermit.ensureAdmitted();
            ProviderRequestSpec providerRequest = providerAdapter.embeddingRequest(request, defaultEmbeddingModel);
            HttpRequest httpRequest = requestFactory.create(providerRequest);

            AiHttpResult<String> result = httpExecutor.send(new AiHttpRequestSpec(
                    httpRequest,
                    "embedding request",
                    providerRequest.operation(),
                    providerRequest.model(),
                    providerRequest.path(),
                    false,
                    providerRequest.body()), bufferedResponseHandler, control, circuitPermit);
            HttpResponse<String> response = result.response();
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                checkCallControl(
                        control, "Embedding request", providerRequest, result, response.statusCode());
                httpExecutor.emitPayloadFailure(
                        providerRequest.operation(), providerRequest.model(), providerRequest.path(), false,
                        response.statusCode(), response.body());
                AiException exception = ProviderResponseSupport.providerError(providerAdapter,
                        "Embedding request", response.statusCode(), response.body());
                httpExecutor.emitFailure(
                        providerRequest.operation(), providerRequest.model(), providerRequest.path(), false,
                        result.attempt(), response.statusCode(), result.duration(), exception);
                throw exception;
            }
            try {
                control.throwIfStopped("Embedding request");
                httpExecutor.emitPayloadResponse(
                        providerRequest.operation(), providerRequest.model(), providerRequest.path(), false,
                        response.statusCode(), response.body());
                EmbeddingResult embeddingResult = providerAdapter.parseEmbeddingResult(response.body());
                ProviderResponseSupport.validateEmbeddings(request, embeddingResult);
                control.throwIfStopped("Embedding request");
                EmbeddingUsage usage = embeddingResult.usage();
                httpExecutor.emitSuccess(
                        providerRequest.operation(),
                        eventModel(providerRequest.model(), embeddingResult.model()),
                        providerRequest.path(),
                        false,
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        null,
                        usage == null ? null : new ChatUsage(
                                usage.inputTokens(), 0, usage.totalTokens()));
                call.succeeded();
                return embeddingResult;
            } catch (AiException e) {
                httpExecutor.emitFailure(
                        providerRequest.operation(), providerRequest.model(), providerRequest.path(), false,
                        result.attempt(), response.statusCode(), result.duration(), e);
                throw e;
            }
        }
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        return chat(request, AiCallOptions.none());
    }

    @Override
    public ChatResponse chat(ChatRequest request, AiCallOptions options) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(options, "options must not be null");
        try (AiLogicalCall call = AiLogicalCall.start(
                        eventListener, "chat", false, "Chat request");
                AiCallControl control = call.control(AiCallControl.start(options));
                AiCircuitBreaker.Permit circuitPermit = call.protect(circuitBreaker);
                AiConcurrencyLimiter.Permit ignored = call.acquire(concurrencyLimiter)) {
            control.throwIfStopped("Chat request");
            circuitPermit.ensureAdmitted();
            ProviderRequestSpec providerRequest = providerAdapter.chatRequest(request, defaultModel, false);
            HttpRequest httpRequest = requestFactory.create(providerRequest);

            AiHttpResult<String> result = httpExecutor.send(new AiHttpRequestSpec(
                    httpRequest,
                    "chat request",
                    providerRequest.operation(),
                    providerRequest.model(),
                    providerRequest.path(),
                    providerRequest.stream(),
                    providerRequest.body()), bufferedResponseHandler, control, circuitPermit);
            HttpResponse<String> response = result.response();
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                checkCallControl(control, "Chat request", providerRequest, result, response.statusCode());
                httpExecutor.emitPayloadFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        response.statusCode(),
                        response.body());
                AiException exception = ProviderResponseSupport.providerError(providerAdapter,
                        "Chat request", response.statusCode(), response.body());
                httpExecutor.emitFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        exception);
                throw exception;
            }
            try {
                control.throwIfStopped("Chat request");
                httpExecutor.emitPayloadResponse(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        response.statusCode(),
                        response.body());
                ChatResponse chatResponse = providerAdapter.parseChatResponse(response.body());
                ensureOutputWithinLimit(chatResponse);
                control.throwIfStopped("Chat request");
                httpExecutor.emitSuccess(
                        providerRequest.operation(),
                        eventModel(providerRequest.model(), chatResponse.model()),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        chatResponse.finishReason(),
                        chatResponse.usage());
                call.succeeded();
                return chatResponse;
            } catch (AiException e) {
                httpExecutor.emitFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        e);
                throw e;
            }
        }
    }

    @Override
    public ChatStream stream(ChatRequest request) {
        return stream(request, AiCallOptions.none());
    }

    @Override
    public ChatStream stream(ChatRequest request, AiCallOptions options) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(options, "options must not be null");
        AiLogicalCall call = AiLogicalCall.start(
                eventListener, "chat.stream", true, "Streaming chat request");
        AiCallControl control = call.control(AiCallControl.start(options));
        AiCircuitBreaker.Permit circuitPermit = null;
        AiConcurrencyLimiter.Permit permit = null;
        boolean lifetimeTransferred = false;
        InputStream controlledBody = null;
        try {
            circuitPermit = call.protect(circuitBreaker);
            permit = call.acquire(concurrencyLimiter);
            control.throwIfStopped("Streaming chat request");
            circuitPermit.ensureAdmitted();
            ProviderRequestSpec providerRequest = providerAdapter.chatRequest(request, defaultModel, true);
            HttpRequest httpRequest = requestFactory.create(providerRequest);

            AiHttpResult<InputStream> result = httpExecutor.send(new AiHttpRequestSpec(
                    httpRequest,
                    "streaming chat request",
                    providerRequest.operation(),
                    providerRequest.model(),
                    providerRequest.path(),
                    providerRequest.stream(),
                    providerRequest.body()), streamingResponseHandler, control, circuitPermit);
            circuitPermit.close();
            circuitPermit = null;
            HttpResponse<InputStream> response = result.response();
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String errorBody;
                try {
                    errorBody = readBodyWithControl(
                            response.body(), control, "Streaming chat request");
                } catch (AiException failure) {
                    emitAttemptFailure(providerRequest, result, response.statusCode(), failure);
                    throw failure;
                }
                httpExecutor.emitPayloadFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        response.statusCode(),
                        errorBody);
                AiException exception = ProviderResponseSupport.providerError(providerAdapter,
                        "Streaming chat request",
                        response.statusCode(),
                        errorBody);
                httpExecutor.emitFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        exception);
                throw exception;
            }
            AiConcurrencyLimiter.Permit streamPermit = permit;
            controlledBody = new AiControlledInputStream(
                    response.body(),
                    control,
                    "Streaming chat request",
                    streamPermit::close,
                    streamCompletion(call));
            permit = null;
            checkCallControl(
                    control, "Streaming chat request", providerRequest, result, response.statusCode());
            httpExecutor.emitSuccess(
                    providerRequest.operation(),
                    providerRequest.model(),
                    providerRequest.path(),
                    providerRequest.stream(),
                    result.attempt(),
                    response.statusCode(),
                    result.duration(),
                    null,
                    null);
            long streamOpenNanos = System.nanoTime();
            Consumer<AiException> failureListener = streamFailureListener(
                    control,
                    "Streaming chat request",
                    providerRequest,
                    result,
                    response.statusCode(),
                    streamOpenNanos,
                    call);
            control.onTermination(call::close);
            ChatStream stream = new ChatStream(
                    controlledBody,
                    (event, data) -> providerAdapter.parseChatStreamDelta(event, data),
                    failureListener,
                    maxStreamEventBytes,
                    maxOutputBytes);
            lifetimeTransferred = true;
            return stream;
        } catch (RuntimeException failure) {
            call.failed(failure);
            throw failure;
        } finally {
            if (!lifetimeTransferred) {
                closeQuietly(controlledBody);
                if (circuitPermit != null) {
                    circuitPermit.close();
                }
                if (permit != null) {
                    permit.close();
                }
                control.close();
                call.close();
            }
        }
    }

    @Override
    public ResponseResult respond(ResponseRequest request) {
        return respond(request, AiCallOptions.none());
    }

    @Override
    public ResponseResult respond(ResponseRequest request, AiCallOptions options) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(options, "options must not be null");
        try (AiLogicalCall call = AiLogicalCall.start(
                        eventListener, "response", false, "Response request");
                AiCallControl control = call.control(AiCallControl.start(options));
                AiCircuitBreaker.Permit circuitPermit = call.protect(circuitBreaker);
                AiConcurrencyLimiter.Permit ignored = call.acquire(concurrencyLimiter)) {
            control.throwIfStopped("Response request");
            circuitPermit.ensureAdmitted();
            ProviderRequestSpec providerRequest = providerAdapter.responseRequest(request, defaultModel, false);
            HttpRequest httpRequest = requestFactory.create(providerRequest);

            AiHttpResult<String> result = httpExecutor.send(new AiHttpRequestSpec(
                    httpRequest,
                    "response request",
                    providerRequest.operation(),
                    providerRequest.model(),
                    providerRequest.path(),
                    providerRequest.stream(),
                    providerRequest.body()), bufferedResponseHandler, control, circuitPermit);
            HttpResponse<String> response = result.response();
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                checkCallControl(
                        control, "Response request", providerRequest, result, response.statusCode());
                httpExecutor.emitPayloadFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        response.statusCode(),
                        response.body());
                AiException exception = ProviderResponseSupport.providerError(providerAdapter,
                        "Response request", response.statusCode(), response.body());
                httpExecutor.emitFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        exception);
                throw exception;
            }
            try {
                control.throwIfStopped("Response request");
                httpExecutor.emitPayloadResponse(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        response.statusCode(),
                        response.body());
                ResponseResult responseResult = providerAdapter.parseResponseResult(response.body());
                ensureOutputWithinLimit(responseResult);
                control.throwIfStopped("Response request");
                httpExecutor.emitSuccess(
                        providerRequest.operation(),
                        responseResult.model() == null ? providerRequest.model() : responseResult.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        responseResult.status(),
                        null);
                call.succeeded();
                return responseResult;
            } catch (AiException e) {
                httpExecutor.emitFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        e);
                throw e;
            }
        }
    }

    @Override
    public ResponseStream streamResponse(ResponseRequest request) {
        return streamResponse(request, AiCallOptions.none());
    }

    @Override
    public ResponseStream streamResponse(ResponseRequest request, AiCallOptions options) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(options, "options must not be null");
        AiLogicalCall call = AiLogicalCall.start(
                eventListener, "response.stream", true, "Streaming response request");
        AiCallControl control = call.control(AiCallControl.start(options));
        AiCircuitBreaker.Permit circuitPermit = null;
        AiConcurrencyLimiter.Permit permit = null;
        boolean lifetimeTransferred = false;
        InputStream controlledBody = null;
        try {
            circuitPermit = call.protect(circuitBreaker);
            permit = call.acquire(concurrencyLimiter);
            control.throwIfStopped("Streaming response request");
            circuitPermit.ensureAdmitted();
            ProviderRequestSpec providerRequest = providerAdapter.responseRequest(request, defaultModel, true);
            HttpRequest httpRequest = requestFactory.create(providerRequest);

            AiHttpResult<InputStream> result = httpExecutor.send(new AiHttpRequestSpec(
                    httpRequest,
                    "streaming response request",
                    providerRequest.operation(),
                    providerRequest.model(),
                    providerRequest.path(),
                    providerRequest.stream(),
                    providerRequest.body()), streamingResponseHandler, control, circuitPermit);
            circuitPermit.close();
            circuitPermit = null;
            HttpResponse<InputStream> response = result.response();
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String errorBody;
                try {
                    errorBody = readBodyWithControl(
                            response.body(), control, "Streaming response request");
                } catch (AiException failure) {
                    emitAttemptFailure(providerRequest, result, response.statusCode(), failure);
                    throw failure;
                }
                httpExecutor.emitPayloadFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        response.statusCode(),
                        errorBody);
                AiException exception = ProviderResponseSupport.providerError(providerAdapter,
                        "Streaming response request",
                        response.statusCode(),
                        errorBody);
                httpExecutor.emitFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        response.statusCode(),
                        result.duration(),
                        exception);
                throw exception;
            }
            AiConcurrencyLimiter.Permit streamPermit = permit;
            controlledBody = new AiControlledInputStream(
                    response.body(),
                    control,
                    "Streaming response request",
                    streamPermit::close,
                    streamCompletion(call));
            permit = null;
            checkCallControl(
                    control, "Streaming response request", providerRequest, result, response.statusCode());
            httpExecutor.emitSuccess(
                    providerRequest.operation(),
                    providerRequest.model(),
                    providerRequest.path(),
                    providerRequest.stream(),
                    result.attempt(),
                    response.statusCode(),
                    result.duration(),
                    null,
                    null);
            long streamOpenNanos = System.nanoTime();
            Consumer<AiException> failureListener = streamFailureListener(
                    control,
                    "Streaming response request",
                    providerRequest,
                    result,
                    response.statusCode(),
                    streamOpenNanos,
                    call);
            control.onTermination(call::close);
            ResponseStream stream = new ResponseStream(
                    controlledBody,
                    providerAdapter::parseResponseStreamDelta,
                    failureListener,
                    maxStreamEventBytes,
                    maxOutputBytes);
            lifetimeTransferred = true;
            return stream;
        } catch (RuntimeException failure) {
            call.failed(failure);
            throw failure;
        } finally {
            if (!lifetimeTransferred) {
                closeQuietly(controlledBody);
                if (circuitPermit != null) {
                    circuitPermit.close();
                }
                if (permit != null) {
                    permit.close();
                }
                control.close();
                call.close();
            }
        }
    }

    private void checkCallControl(
            AiCallControl control,
            String requestDescription,
            ProviderRequestSpec providerRequest,
            AiHttpResult<?> result,
            int statusCode) {
        try {
            control.throwIfStopped(requestDescription);
        } catch (AiCallCancelledException | AiDeadlineExceededException failure) {
            emitAttemptFailure(providerRequest, result, statusCode, failure);
            throw failure;
        }
    }

    private void emitAttemptFailure(
            ProviderRequestSpec providerRequest,
            AiHttpResult<?> result,
            int statusCode,
            AiException failure) {
        httpExecutor.emitFailure(
                providerRequest.operation(),
                providerRequest.model(),
                providerRequest.path(),
                providerRequest.stream(),
                result.attempt(),
                statusCode,
                result.duration(),
                failure);
    }

    private Consumer<AiException> streamFailureListener(
            AiCallControl control,
            String requestDescription,
            ProviderRequestSpec providerRequest,
            AiHttpResult<?> result,
            int statusCode,
            long streamOpenNanos,
            AiLogicalCall call) {
        AtomicBoolean emitted = new AtomicBoolean();
        Consumer<AiException> listener = failure -> {
            call.failed(failure);
            if (emitted.compareAndSet(false, true)) {
                httpExecutor.emitFailure(
                        providerRequest.operation(),
                        providerRequest.model(),
                        providerRequest.path(),
                        providerRequest.stream(),
                        result.attempt(),
                        statusCode,
                        result.duration().plus(AiHttpExecutor.elapsedSince(streamOpenNanos)),
                        failure);
            }
        };
        // Emit a terminal signal even when a caller cancels a returned stream
        // but never asks the iterator for another item. A later read observes
        // the same exception, and the atomic guard prevents duplicate events.
        control.onTermination(() -> {
            AiException failure = control.failure(requestDescription, null);
            if (failure != null) {
                listener.accept(failure);
            }
        });
        return listener;
    }

    private static Consumer<IOException> streamCompletion(AiLogicalCall call) {
        return failure -> {
            if (failure != null) {
                call.failed(failure);
            }
            call.complete();
        };
    }

    private static void closeQuietly(InputStream body) {
        if (body == null) {
            return;
        }
        try {
            body.close();
        } catch (IOException | RuntimeException ignored) {
            // Preserve the primary stream-opening failure while still making a
            // best effort to release the provider response body.
        }
    }

    private static String readBodyWithControl(
            InputStream body,
            AiCallControl control,
            String requestDescription) {
        try (AiCallControl.Registration ignored = control.onTermination(() -> closeQuietly(body))) {
            try {
                return AiHttpExecutor.readBody(body);
            } catch (AiException failure) {
                AiException stopped = control.failure(requestDescription, failure);
                if (stopped != null) {
                    throw stopped;
                }
                throw failure;
            }
        }
    }

    private String eventModel(String requestModel, String responseModel) {
        return responseModel == null ? requestModel : responseModel;
    }

    private void ensureOutputWithinLimit(ChatResponse response) {
        AiOutputLimit limit = AiOutputLimit.of(maxOutputBytes);
        limit.count(response);
    }

    private void ensureOutputWithinLimit(ResponseResult result) {
        AiOutputLimit limit = AiOutputLimit.of(maxOutputBytes);
        limit.count(result);
    }

    /**
     * Builder for {@link AiClient}.
     */
    public static final class Builder {
        private String apiKey;
        private String baseUrl;
        private String defaultModel;
        private String defaultEmbeddingModel;
        private Duration timeout;
        private RetryPolicy retryPolicy;
        private CircuitBreakerPolicy circuitBreakerPolicy;
        private AiEventListener eventListener;
        private AiPayloadDiagnosticsListener payloadDiagnosticsListener;
        private AiRedactionPolicy redactionPolicy;
        private HttpClient httpClient;
        private AiProvider provider;
        private AiProviderPreset providerPreset;
        private Integer maxRequestBytes;
        private Integer maxBufferedResponseBytes;
        private Integer maxStreamEventBytes;
        private Integer maxOutputBytes;
        private Integer maxConcurrentCalls;
        private Integer maxQueuedCalls;

        private Builder() {}

        /** Sets the provider API key used by the selected protocol. */
        public Builder apiKey(String apiKey) {
            this.apiKey = apiKey;
            return this;
        }

        /** Sets the provider base URL, with or without a trailing slash. */
        public Builder baseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
            return this;
        }

        /** Sets the model used when a request does not provide its own model. */
        public Builder defaultModel(String defaultModel) {
            this.defaultModel = defaultModel;
            return this;
        }

        /**
         * Sets the model used when an embedding request does not provide its own model.
         *
         * <p>When this setting is omitted, embeddings continue to use
         * {@link #defaultModel(String)} for backward compatibility. A request-level
         * model remains the highest-precedence choice.
         *
         * @param defaultEmbeddingModel provider embedding model name
         * @return this builder
         */
        public Builder defaultEmbeddingModel(String defaultEmbeddingModel) {
            this.defaultEmbeddingModel = defaultEmbeddingModel;
            return this;
        }

        /**
         * Sets the provider protocol used to translate SDK requests to HTTP payloads.
         *
         * <p>The default is {@link AiProvider#OPENAI_COMPATIBLE}. The builder
         * accepts a provider enum instead of an internal adapter instance so
         * application code does not depend on provider wire-shape internals.
         *
         * @param provider provider protocol to use
         * @return this builder
         */
        public Builder provider(AiProvider provider) {
            this.provider = Objects.requireNonNull(provider, "provider must not be null");
            return this;
        }

        /**
         * Applies a known provider preset for OpenAI-compatible model services.
         *
         * <p>Presets select only the protocol and expose documented endpoints
         * through {@link AiProviderPreset#baseUrl()} for external configuration.
         * Runtime still requires an explicit {@link #baseUrl(String)}; presets
         * contain no credentials, model defaults, or feature guarantees. An
         * explicit {@link #provider(AiProvider)} call wins.
         *
         * @param providerPreset provider preset to apply
         * @return this builder
         */
        public Builder providerPreset(AiProviderPreset providerPreset) {
            this.providerPreset = Objects.requireNonNull(providerPreset, "providerPreset must not be null");
            return this;
        }

        /** Sets the HTTP connection and request timeout. */
        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        /** Sets retry behavior for transient response statuses and send failures. */
        public Builder retryPolicy(RetryPolicy retryPolicy) {
            this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy must not be null");
            return this;
        }

        /**
         * Enables a per-client circuit breaker for sustained provider outages.
         * Omission preserves the existing behavior without circuit state.
         *
         * @param circuitBreakerPolicy circuit breaker settings
         * @return this builder
         */
        public Builder circuitBreakerPolicy(CircuitBreakerPolicy circuitBreakerPolicy) {
            this.circuitBreakerPolicy = Objects.requireNonNull(
                    circuitBreakerPolicy, "circuitBreakerPolicy must not be null");
            return this;
        }

        /** Limits serialized UTF-8 JSON bytes before transport publication. */
        public Builder maxRequestBytes(int maxRequestBytes) {
            this.maxRequestBytes = maxRequestBytes;
            return this;
        }

        /**
         * Limits each response body buffered for JSON or provider-error parsing.
         * Successful event streams remain incremental and are not capped here.
         *
         * @param maxBufferedResponseBytes positive byte limit
         * @return this builder
         */
        public Builder maxBufferedResponseBytes(int maxBufferedResponseBytes) {
            this.maxBufferedResponseBytes = maxBufferedResponseBytes;
            return this;
        }

        /**
         * Limits each successful server-sent event before its fields are
         * decoded or joined. The count resets at every SSE event boundary and
         * therefore does not cap legitimate long-running streams.
         *
         * @param maxStreamEventBytes positive per-event byte limit
         * @return this builder
         */
        public Builder maxStreamEventBytes(int maxStreamEventBytes) {
            this.maxStreamEventBytes = maxStreamEventBytes;
            return this;
        }

        /**
         * Limits cumulative generated text and tool-argument bytes for one
         * successful Chat or Responses logical call. Buffered body limits still
         * protect raw provider JSON; this limit bounds application-visible
         * output after provider parsing, including long event streams.
         *
         * @param maxOutputBytes positive cumulative output byte limit
         * @return this builder
         */
        public Builder maxOutputBytes(int maxOutputBytes) {
            this.maxOutputBytes = maxOutputBytes;
            return this;
        }

        /**
         * Limits active logical calls. Waiters remain fair and observe their
         * {@link AiCallOptions}; streams retain a slot until closed or exhausted.
         *
         * @param maxConcurrentCalls positive per-client call limit
         * @return this builder
         */
        public Builder maxConcurrentCalls(int maxConcurrentCalls) {
            this.maxConcurrentCalls = maxConcurrentCalls;
            return this;
        }

        /**
         * Bounds calls waiting behind {@link #maxConcurrentCalls(int)}. Zero
         * rejects when active slots are full; omission keeps unlimited waiting.
         *
         * @param maxQueuedCalls non-negative per-client waiting-call limit
         * @return this builder
         */
        public Builder maxQueuedCalls(int maxQueuedCalls) {
            this.maxQueuedCalls = maxQueuedCalls;
            return this;
        }

        /**
         * Sets a listener for safe request lifecycle events.
         *
         * <p>Events intentionally expose metadata such as operation, model,
         * status, duration, and attempt number; they do not include API keys,
         * prompts, generated text, tool arguments, or raw provider bodies.
         *
         * @param eventListener listener to receive request diagnostics
         * @return this builder
         */
        public Builder eventListener(AiEventListener eventListener) {
            this.eventListener = Objects.requireNonNull(eventListener, "eventListener must not be null");
            return this;
        }

        /**
         * Sets an opt-in listener for redacted provider request and response payloads.
         *
         * <p>Payload diagnostics are disabled by default. Even with redaction,
         * applications should enable this only for controlled troubleshooting
         * with appropriate log retention and access controls.
         *
         * @param payloadDiagnosticsListener listener to receive redacted payload diagnostics
         * @return this builder
         */
        public Builder payloadDiagnosticsListener(AiPayloadDiagnosticsListener payloadDiagnosticsListener) {
            this.payloadDiagnosticsListener = Objects.requireNonNull(
                    payloadDiagnosticsListener,
                    "payloadDiagnosticsListener must not be null");
            return this;
        }

        /** Sets the redaction policy used before opt-in payload diagnostics. */
        public Builder redactionPolicy(AiRedactionPolicy redactionPolicy) {
            this.redactionPolicy = Objects.requireNonNull(redactionPolicy, "redactionPolicy must not be null");
            return this;
        }

        /**
         * Sets the HTTP client used by this SDK client.
         *
         * <p>This hook is useful for tests and applications that need a
         * preconfigured JDK HTTP client, for example to customize proxy,
         * executor, authenticator, or TLS behavior.
         *
         * @param httpClient HTTP client to use for requests
         * @return this builder
         */
        public Builder httpClient(HttpClient httpClient) {
            this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
            return this;
        }

        /**
         * Builds the client after validating required configuration.
         *
         * @return configured AI client
         */
        public AiClient build() {
            return new AiClient(this);
        }
    }

}
