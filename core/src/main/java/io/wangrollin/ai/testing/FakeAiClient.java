package io.wangrollin.ai.testing;

import io.wangrollin.ai.chat.ChatDelta;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatResponse;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiChatClient;
import io.wangrollin.ai.client.AiEmbeddingClient;
import io.wangrollin.ai.client.AiResponseClient;
import io.wangrollin.ai.embedding.Embedding;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.embedding.EmbeddingResult;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.internal.openai.OpenAiChatCodec;
import io.wangrollin.ai.internal.openai.OpenAiResponseCodec;
import io.wangrollin.ai.response.ResponseDelta;
import io.wangrollin.ai.response.ResponseRequest;
import io.wangrollin.ai.response.ResponseResult;
import io.wangrollin.ai.response.ResponseStream;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.function.Consumer;

/**
 * In-memory chat, Responses, and Embeddings client for application tests.
 *
 * <p>The fake records requests and returns preconfigured outcomes without
 * reading API keys, opening sockets, or depending on provider availability.
 * Configure one outcome per expected call; missing outcomes fail fast so tests
 * do not accidentally accept unexpected AI interactions.
 */
public final class FakeAiClient implements AiChatClient, AiResponseClient, AiEmbeddingClient {
    private static final OpenAiChatCodec OPEN_AI_CODEC = new OpenAiChatCodec();
    private static final OpenAiResponseCodec OPEN_AI_RESPONSE_CODEC = new OpenAiResponseCodec();

    private final Queue<Outcome<ChatRequest, ChatResponse>> chatOutcomes;
    private final Queue<Outcome<ChatRequest, ChatStreamResponse>> streamOutcomes;
    private final Queue<Outcome<ResponseRequest, ResponseResult>> responseOutcomes;
    private final Queue<Outcome<ResponseRequest, ResponseStreamResponse>> responseStreamOutcomes;
    private final Queue<Outcome<EmbeddingRequest, EmbeddingResult>> embeddingOutcomes;
    private final List<ChatRequest> requests = new ArrayList<>();
    private final List<ResponseRequest> responseRequests = new ArrayList<>();
    private final List<EmbeddingRequest> embeddingRequests = new ArrayList<>();

    private FakeAiClient(Builder builder) {
        this.chatOutcomes = new ArrayDeque<>(builder.chatOutcomes);
        this.streamOutcomes = new ArrayDeque<>(builder.streamOutcomes);
        this.responseOutcomes = new ArrayDeque<>(builder.responseOutcomes);
        this.responseStreamOutcomes = new ArrayDeque<>(builder.responseStreamOutcomes);
        this.embeddingOutcomes = new ArrayDeque<>(builder.embeddingOutcomes);
    }

    /**
     * Starts building an in-memory fake client.
     *
     * @return fake client builder
     */
    public static Builder builder() {
        return new Builder();
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        return chat(request, AiCallOptions.none());
    }

    @Override
    public ChatResponse chat(ChatRequest request, AiCallOptions options) {
        requireActive(options, "Chat request");
        ChatRequest recordedRequest = Objects.requireNonNull(request, "request must not be null");
        requests.add(recordedRequest);
        Outcome<ChatRequest, ChatResponse> outcome = chatOutcomes.poll();
        if (outcome == null) {
            throw new AiException("No fake chat response configured");
        }
        outcome.assertRequest(recordedRequest);
        return outcome.resolve();
    }

    @Override
    public ChatStream stream(ChatRequest request) {
        return stream(request, AiCallOptions.none());
    }

    @Override
    public ChatStream stream(ChatRequest request, AiCallOptions options) {
        requireActive(options, "Streaming chat request");
        ChatRequest recordedRequest = Objects.requireNonNull(request, "request must not be null");
        requests.add(recordedRequest);
        Outcome<ChatRequest, ChatStreamResponse> outcome = streamOutcomes.poll();
        if (outcome == null) {
            throw new AiException("No fake stream response configured");
        }
        outcome.assertRequest(recordedRequest);
        return outcome.resolve().stream();
    }

    @Override
    public ResponseResult respond(ResponseRequest request) {
        return respond(request, AiCallOptions.none());
    }

    @Override
    public ResponseResult respond(ResponseRequest request, AiCallOptions options) {
        requireActive(options, "Response request");
        ResponseRequest recordedRequest = Objects.requireNonNull(request, "request must not be null");
        responseRequests.add(recordedRequest);
        Outcome<ResponseRequest, ResponseResult> outcome = responseOutcomes.poll();
        if (outcome == null) {
            throw new AiException("No fake response result configured");
        }
        outcome.assertRequest(recordedRequest);
        return outcome.resolve();
    }

    @Override
    public ResponseStream streamResponse(ResponseRequest request) {
        return streamResponse(request, AiCallOptions.none());
    }

    @Override
    public ResponseStream streamResponse(ResponseRequest request, AiCallOptions options) {
        requireActive(options, "Streaming response request");
        ResponseRequest recordedRequest = Objects.requireNonNull(request, "request must not be null");
        responseRequests.add(recordedRequest);
        Outcome<ResponseRequest, ResponseStreamResponse> outcome = responseStreamOutcomes.poll();
        if (outcome == null) {
            throw new AiException("No fake response stream configured");
        }
        outcome.assertRequest(recordedRequest);
        return outcome.resolve().stream();
    }

    @Override
    public EmbeddingResult embed(EmbeddingRequest request) {
        return embed(request, AiCallOptions.none());
    }

    @Override
    public EmbeddingResult embed(EmbeddingRequest request, AiCallOptions options) {
        requireActive(options, "Embedding request");
        EmbeddingRequest recordedRequest = Objects.requireNonNull(request, "request must not be null");
        embeddingRequests.add(recordedRequest);
        Outcome<EmbeddingRequest, EmbeddingResult> outcome = embeddingOutcomes.poll();
        if (outcome == null) {
            throw new AiException("No fake embedding result configured");
        }
        outcome.assertRequest(recordedRequest);
        return outcome.resolve();
    }

    /**
     * Verifies that every configured fake outcome was consumed.
     *
     * <p>Request assertions detect incorrect calls when they happen, while this
     * final check detects calls that never happened. The method is explicit so
     * existing tests can keep using the fake as a simple stub without adopting
     * strict interaction verification.
     *
     * @throws AssertionError when one or more configured outcomes remain
     */
    public void verifyComplete() {
        List<String> remaining = new ArrayList<>();
        addRemaining(remaining, "chat", chatOutcomes.size());
        addRemaining(remaining, "chatStream", streamOutcomes.size());
        addRemaining(remaining, "response", responseOutcomes.size());
        addRemaining(remaining, "responseStream", responseStreamOutcomes.size());
        addRemaining(remaining, "embedding", embeddingOutcomes.size());
        if (!remaining.isEmpty()) {
            throw new AssertionError("Unconsumed fake outcomes: " + String.join(", ", remaining));
        }
    }

    /**
     * Returns all requests in call order. The list is defensive so tests can
     * inspect calls without mutating the fake's internal history.
     *
     * @return immutable request history
     */
    public List<ChatRequest> requests() {
        return List.copyOf(requests);
    }

    /**
     * Returns all Responses API requests in call order. Chat request history
     * stays separate so existing tests that assert {@link #requests()} do not
     * need to filter by operation kind.
     *
     * @return immutable Responses API request history
     */
    public List<ResponseRequest> responseRequests() {
        return List.copyOf(responseRequests);
    }

    /**
     * Returns all embedding requests in call order.
     *
     * @return immutable embedding request history
     */
    public List<EmbeddingRequest> embeddingRequests() {
        return List.copyOf(embeddingRequests);
    }

    private static ChatStream streamFrom(List<ChatDelta> deltas) {
        StringBuilder body = new StringBuilder();
        for (ChatDelta delta : deltas) {
            body.append("data: ")
                    .append(serializeDelta(delta))
                    .append("\n\n");
        }
        body.append("data: [DONE]\n\n");
        return new ChatStream(
                new ByteArrayInputStream(body.toString().getBytes(StandardCharsets.UTF_8)),
                OPEN_AI_CODEC::parseStreamDelta);
    }

    private static ChatStream malformedStreamFrom(String data) {
        String body = "data: " + data + "\n\n";
        return new ChatStream(
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)),
                OPEN_AI_CODEC::parseStreamDelta);
    }

    private static ResponseStream responseStreamFrom(List<ResponseDelta> deltas) {
        StringBuilder body = new StringBuilder();
        for (ResponseDelta delta : deltas) {
            body.append("data: ")
                    .append(OPEN_AI_RESPONSE_CODEC.serializeStreamDelta(delta))
                    .append("\n\n");
        }
        body.append("data: [DONE]\n\n");
        return new ResponseStream(
                new ByteArrayInputStream(body.toString().getBytes(StandardCharsets.UTF_8)),
                OPEN_AI_RESPONSE_CODEC::parseStreamDelta);
    }

    private static ResponseStream malformedResponseStreamFrom(String data) {
        String body = "data: " + data + "\n\n";
        return new ResponseStream(
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)),
                OPEN_AI_RESPONSE_CODEC::parseStreamDelta);
    }

    private static String serializeDelta(ChatDelta delta) {
        return OPEN_AI_CODEC.serializeStreamDelta(delta);
    }

    private static void addRemaining(List<String> remaining, String operation, int count) {
        if (count > 0) {
            remaining.add(operation + "=" + count);
        }
    }

    private static void requireActive(AiCallOptions options, String requestDescription) {
        AiCallOptions required = Objects.requireNonNull(options, "options must not be null");
        if (required.cancellationToken().isCancellationRequested()) {
            // Fake outcomes resolve immediately, so only a cancellation already
            // visible at invocation time can stop them deterministically.
            throw new AiCallCancelledException(requestDescription + " was cancelled");
        }
    }

    private record Outcome<R, T>(T value, RuntimeException failure, Consumer<R> requestAssertion) {
        private void assertRequest(R request) {
            if (requestAssertion != null) {
                requestAssertion.accept(request);
            }
        }

        private T resolve() {
            if (failure != null) {
                throw failure;
            }
            return value;
        }
    }

    private record ChatStreamResponse(List<ChatDelta> deltas, String malformedEventData) {
        private ChatStream stream() {
            if (malformedEventData != null) {
                return malformedStreamFrom(malformedEventData);
            }
            return streamFrom(deltas);
        }
    }

    private record ResponseStreamResponse(List<ResponseDelta> deltas, String malformedEventData) {
        private ResponseStream stream() {
            if (malformedEventData != null) {
                return malformedResponseStreamFrom(malformedEventData);
            }
            return responseStreamFrom(deltas);
        }
    }

    /**
     * Builder for {@link FakeAiClient}.
     */
    public static final class Builder {
        private final List<Outcome<ChatRequest, ChatResponse>> chatOutcomes = new ArrayList<>();
        private final List<Outcome<ChatRequest, ChatStreamResponse>> streamOutcomes = new ArrayList<>();
        private final List<Outcome<ResponseRequest, ResponseResult>> responseOutcomes = new ArrayList<>();
        private final List<Outcome<ResponseRequest, ResponseStreamResponse>> responseStreamOutcomes =
                new ArrayList<>();
        private final List<Outcome<EmbeddingRequest, EmbeddingResult>> embeddingOutcomes = new ArrayList<>();

        private Builder() {
        }

        /**
         * Adds a text-only chat response outcome.
         *
         * @param text response text to return
         * @return this builder
         */
        public Builder chatResponse(String text) {
            return chatResponse(new ChatResponse(text));
        }

        /**
         * Adds a full chat response outcome.
         *
         * @param response response to return
         * @return this builder
         */
        public Builder chatResponse(ChatResponse response) {
            chatOutcomes.add(success(response, "response"));
            return this;
        }

        /**
         * Adds a text-only chat response with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param text response text to return
         * @return this builder
         */
        public Builder chatResponse(Consumer<ChatRequest> requestAssertion, String text) {
            return chatResponse(requestAssertion, new ChatResponse(text));
        }

        /**
         * Adds a full chat response with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param response response to return
         * @return this builder
         */
        public Builder chatResponse(Consumer<ChatRequest> requestAssertion, ChatResponse response) {
            chatOutcomes.add(success(response, "response", requestAssertion));
            return this;
        }

        /**
         * Adds a chat failure outcome.
         *
         * @param failure exception to throw
         * @return this builder
         */
        public Builder chatFailure(RuntimeException failure) {
            chatOutcomes.add(failure(failure));
            return this;
        }

        /**
         * Adds a chat failure with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed before the failure is thrown
         * @param failure exception to throw
         * @return this builder
         */
        public Builder chatFailure(Consumer<ChatRequest> requestAssertion, RuntimeException failure) {
            chatOutcomes.add(failure(failure, requestAssertion));
            return this;
        }

        /**
         * Adds a streaming response outcome from vararg deltas.
         *
         * @param deltas deltas to emit
         * @return this builder
         */
        public Builder streamDeltas(ChatDelta... deltas) {
            Objects.requireNonNull(deltas, "deltas must not be null");
            return streamDeltas(List.of(deltas));
        }

        /**
         * Adds a streaming response outcome from list deltas.
         *
         * @param deltas deltas to emit
         * @return this builder
         */
        public Builder streamDeltas(List<ChatDelta> deltas) {
            Objects.requireNonNull(deltas, "deltas must not be null");
            streamOutcomes.add(success(new ChatStreamResponse(List.copyOf(deltas), null)));
            return this;
        }

        /**
         * Adds streaming deltas with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param deltas deltas to emit
         * @return this builder
         */
        public Builder streamDeltas(Consumer<ChatRequest> requestAssertion, ChatDelta... deltas) {
            Objects.requireNonNull(deltas, "deltas must not be null");
            return streamDeltas(requestAssertion, List.of(deltas));
        }

        /**
         * Adds streaming deltas with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param deltas deltas to emit
         * @return this builder
         */
        public Builder streamDeltas(Consumer<ChatRequest> requestAssertion, List<ChatDelta> deltas) {
            Objects.requireNonNull(deltas, "deltas must not be null");
            streamOutcomes.add(success(
                    new ChatStreamResponse(List.copyOf(deltas), null),
                    requestAssertion));
            return this;
        }

        /**
         * Adds a malformed streaming event outcome for parser-failure tests.
         *
         * @param data raw data field to emit
         * @return this builder
         */
        public Builder streamMalformedEvent(String data) {
            streamOutcomes.add(success(new ChatStreamResponse(null, requireText(data, "data"))));
            return this;
        }

        /**
         * Adds a malformed streaming event with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param data raw data field to emit
         * @return this builder
         */
        public Builder streamMalformedEvent(Consumer<ChatRequest> requestAssertion, String data) {
            streamOutcomes.add(success(
                    new ChatStreamResponse(null, requireText(data, "data")),
                    requestAssertion));
            return this;
        }

        /**
         * Adds a stream-opening failure outcome.
         *
         * @param failure exception to throw
         * @return this builder
         */
        public Builder streamFailure(RuntimeException failure) {
            streamOutcomes.add(failure(failure));
            return this;
        }

        /**
         * Adds a stream-opening failure with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed before the failure is thrown
         * @param failure exception to throw
         * @return this builder
         */
        public Builder streamFailure(Consumer<ChatRequest> requestAssertion, RuntimeException failure) {
            streamOutcomes.add(failure(failure, requestAssertion));
            return this;
        }

        /**
         * Adds a text-only Responses API result outcome.
         *
         * @param text response text to return
         * @return this builder
         */
        public Builder responseResult(String text) {
            return responseResult(new ResponseResult(Objects.requireNonNull(text, "text must not be null")));
        }

        /**
         * Adds a full Responses API result outcome.
         *
         * @param result result to return
         * @return this builder
         */
        public Builder responseResult(ResponseResult result) {
            responseOutcomes.add(success(result, "result"));
            return this;
        }

        /**
         * Adds a text-only Responses API result with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param text response text to return
         * @return this builder
         */
        public Builder responseResult(Consumer<ResponseRequest> requestAssertion, String text) {
            return responseResult(requestAssertion, new ResponseResult(Objects.requireNonNull(
                    text,
                    "text must not be null")));
        }

        /**
         * Adds a complete Responses API result with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param result result to return
         * @return this builder
         */
        public Builder responseResult(Consumer<ResponseRequest> requestAssertion, ResponseResult result) {
            responseOutcomes.add(success(result, "result", requestAssertion));
            return this;
        }

        /**
         * Adds a Responses API failure outcome.
         *
         * @param failure exception to throw
         * @return this builder
         */
        public Builder responseFailure(RuntimeException failure) {
            responseOutcomes.add(failure(failure));
            return this;
        }

        /**
         * Adds a Responses API failure with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed before the failure is thrown
         * @param failure exception to throw
         * @return this builder
         */
        public Builder responseFailure(Consumer<ResponseRequest> requestAssertion, RuntimeException failure) {
            responseOutcomes.add(failure(failure, requestAssertion));
            return this;
        }

        /**
         * Adds a streaming Responses API outcome from vararg deltas.
         *
         * @param deltas deltas to emit
         * @return this builder
         */
        public Builder responseStreamDeltas(ResponseDelta... deltas) {
            Objects.requireNonNull(deltas, "deltas must not be null");
            return responseStreamDeltas(List.of(deltas));
        }

        /**
         * Adds a streaming Responses API outcome from list deltas.
         *
         * @param deltas deltas to emit
         * @return this builder
         */
        public Builder responseStreamDeltas(List<ResponseDelta> deltas) {
            Objects.requireNonNull(deltas, "deltas must not be null");
            responseStreamOutcomes.add(success(new ResponseStreamResponse(List.copyOf(deltas), null)));
            return this;
        }

        /**
         * Adds streaming Responses API deltas with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param deltas deltas to emit
         * @return this builder
         */
        public Builder responseStreamDeltas(Consumer<ResponseRequest> requestAssertion, ResponseDelta... deltas) {
            Objects.requireNonNull(deltas, "deltas must not be null");
            return responseStreamDeltas(requestAssertion, List.of(deltas));
        }

        /**
         * Adds streaming Responses API deltas with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param deltas deltas to emit
         * @return this builder
         */
        public Builder responseStreamDeltas(
                Consumer<ResponseRequest> requestAssertion,
                List<ResponseDelta> deltas) {
            Objects.requireNonNull(deltas, "deltas must not be null");
            responseStreamOutcomes.add(success(
                    new ResponseStreamResponse(List.copyOf(deltas), null),
                    requestAssertion));
            return this;
        }

        /**
         * Adds a malformed Responses API streaming event outcome for parser-failure tests.
         *
         * @param data raw data field to emit
         * @return this builder
         */
        public Builder responseStreamMalformedEvent(String data) {
            responseStreamOutcomes.add(success(new ResponseStreamResponse(null, requireText(data, "data"))));
            return this;
        }

        /**
         * Adds a malformed Responses API event with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param data raw data field to emit
         * @return this builder
         */
        public Builder responseStreamMalformedEvent(Consumer<ResponseRequest> requestAssertion, String data) {
            responseStreamOutcomes.add(success(
                    new ResponseStreamResponse(null, requireText(data, "data")),
                    requestAssertion));
            return this;
        }

        /**
         * Adds a Responses API stream-opening failure outcome.
         *
         * @param failure exception to throw
         * @return this builder
         */
        public Builder responseStreamFailure(RuntimeException failure) {
            responseStreamOutcomes.add(failure(failure));
            return this;
        }

        /**
         * Adds a Responses API stream-opening failure with a request assertion.
         *
         * @param requestAssertion assertion executed before the failure is thrown
         * @param failure exception to throw
         * @return this builder
         */
        public Builder responseStreamFailure(
                Consumer<ResponseRequest> requestAssertion,
                RuntimeException failure) {
            responseStreamOutcomes.add(failure(failure, requestAssertion));
            return this;
        }

        /**
         * Adds a complete embedding result outcome.
         *
         * @param result result returned by the next embedding call
         * @return this builder
         */
        public Builder embeddingResult(EmbeddingResult result) {
            embeddingOutcomes.add(success(result, "result"));
            return this;
        }

        /**
         * Adds a complete embedding result with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param result result returned by the next embedding call
         * @return this builder
         */
        public Builder embeddingResult(
                Consumer<EmbeddingRequest> requestAssertion,
                EmbeddingResult result) {
            embeddingOutcomes.add(success(result, "result", requestAssertion));
            return this;
        }

        /**
         * Adds one vector as a convenient single-input embedding outcome.
         *
         * @param values vector components
         * @return this builder
         */
        public Builder embeddingVector(Double... values) {
            Objects.requireNonNull(values, "values must not be null");
            return embeddingResult(new EmbeddingResult(
                    null,
                    List.of(new Embedding(0, List.of(values))),
                    null));
        }

        /**
         * Adds one vector with an assertion for the matching embedding request.
         *
         * @param requestAssertion assertion executed when the call occurs
         * @param values vector components
         * @return this builder
         */
        public Builder embeddingVector(Consumer<EmbeddingRequest> requestAssertion, Double... values) {
            Objects.requireNonNull(values, "values must not be null");
            return embeddingResult(requestAssertion, new EmbeddingResult(
                    null,
                    List.of(new Embedding(0, List.of(values))),
                    null));
        }

        /**
         * Adds an embedding failure outcome.
         *
         * @param failure exception thrown by the next embedding call
         * @return this builder
         */
        public Builder embeddingFailure(RuntimeException failure) {
            embeddingOutcomes.add(failure(failure));
            return this;
        }

        /**
         * Adds an embedding failure with an assertion for the matching request.
         *
         * @param requestAssertion assertion executed before the failure is thrown
         * @param failure exception thrown by the next embedding call
         * @return this builder
         */
        public Builder embeddingFailure(
                Consumer<EmbeddingRequest> requestAssertion,
                RuntimeException failure) {
            embeddingOutcomes.add(failure(failure, requestAssertion));
            return this;
        }

        /**
         * Builds the fake client with the configured response queues.
         *
         * @return fake AI client
         */
        public FakeAiClient build() {
            return new FakeAiClient(this);
        }

        private static String requireText(String value, String name) {
            Objects.requireNonNull(value, name + " must not be null");
            if (value.isBlank()) {
                throw new IllegalArgumentException(name + " must not be blank");
            }
            return value;
        }

        private static <R, T> Outcome<R, T> success(T value) {
            return new Outcome<>(Objects.requireNonNull(value, "value must not be null"), null, null);
        }

        private static <R, T> Outcome<R, T> success(T value, String name) {
            return new Outcome<>(Objects.requireNonNull(value, name + " must not be null"), null, null);
        }

        private static <R, T> Outcome<R, T> success(T value, Consumer<R> requestAssertion) {
            return new Outcome<>(
                    Objects.requireNonNull(value, "value must not be null"),
                    null,
                    requireAssertion(requestAssertion));
        }

        private static <R, T> Outcome<R, T> success(
                T value,
                String name,
                Consumer<R> requestAssertion) {
            return new Outcome<>(
                    Objects.requireNonNull(value, name + " must not be null"),
                    null,
                    requireAssertion(requestAssertion));
        }

        private static <R, T> Outcome<R, T> failure(RuntimeException failure) {
            return new Outcome<>(
                    null,
                    Objects.requireNonNull(failure, "failure must not be null"),
                    null);
        }

        private static <R, T> Outcome<R, T> failure(
                RuntimeException failure,
                Consumer<R> requestAssertion) {
            return new Outcome<>(
                    null,
                    Objects.requireNonNull(failure, "failure must not be null"),
                    requireAssertion(requestAssertion));
        }

        private static <R> Consumer<R> requireAssertion(Consumer<R> requestAssertion) {
            return Objects.requireNonNull(requestAssertion, "requestAssertion must not be null");
        }
    }
}
