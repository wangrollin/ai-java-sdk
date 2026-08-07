package io.wangrollin.ai.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.diagnostic.AiPayloadDiagnosticsListener;
import io.wangrollin.ai.diagnostic.AiPayloadFailureEvent;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.error.AiResponseTooLargeException;
import io.wangrollin.ai.error.AiStreamEventTooLargeException;
import io.wangrollin.ai.response.ResponseRequest;
import io.wangrollin.ai.response.ResponseStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiClientResponseSizeTest {
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void rejectsNonPositiveBufferedResponseLimit() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> AiClient.builder()
                .apiKey("test-key")
                .baseUrl("http://localhost")
                .defaultModel("test-model")
                .maxBufferedResponseBytes(0)
                .build());

        assertTrue(failure.getMessage().contains("maxBufferedResponseBytes"));
    }

    @Test
    void rejectsNonPositiveStreamEventLimit() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> AiClient.builder()
                .apiKey("test-key")
                .baseUrl("http://localhost")
                .defaultModel("test-model")
                .maxStreamEventBytes(0)
                .build());

        assertTrue(failure.getMessage().contains("maxStreamEventBytes"));
    }

    @Test
    void appliesTheSameContentSafeLimitToEveryBufferedApi() throws Exception {
        startServer(exchange -> respond(exchange, 200, switch (exchange.getRequestURI().getPath()) {
            case "/chat/completions" ->
                    "{\"choices\":[{\"message\":{\"content\":\"private oversized chat output\"}}]}";
            case "/responses" -> "{\"output_text\":\"private oversized response output\"}";
            case "/embeddings" -> "{\"data\":[{\"index\":0,\"embedding\":[0.1,0.2]}]}";
            default -> throw new IllegalArgumentException("Unexpected test path");
        }));
        AiClient client = client(16);

        AiResponseTooLargeException chatFailure = assertThrows(
                AiResponseTooLargeException.class,
                () -> client.chat(ChatRequest.builder().message(ChatMessage.user("Hello")).build()));
        AiResponseTooLargeException responseFailure = assertThrows(
                AiResponseTooLargeException.class,
                () -> client.respond(ResponseRequest.builder().input("Hello").build()));
        AiResponseTooLargeException embeddingFailure = assertThrows(
                AiResponseTooLargeException.class,
                () -> client.embed(EmbeddingRequest.builder().input("Hello").build()));

        for (AiResponseTooLargeException failure : Set.of(chatFailure, responseFailure, embeddingFailure)) {
            assertEquals(200, failure.statusCode());
            assertEquals(16, failure.maxBytes());
            assertTrue(failure.observedBytes() > failure.maxBytes());
            assertFalse(failure.getMessage().contains("private"));
        }
    }

    @Test
    void boundsStreamingHttpErrorBodiesBeforeProviderErrorParsing() throws Exception {
        startServer(exchange -> respond(
                exchange, 502, "{\"error\":{\"message\":\"private oversized error\"}}"));

        AiResponseTooLargeException failure = assertThrows(
                AiResponseTooLargeException.class,
                () -> client(16).stream(
                        ChatRequest.builder().message(ChatMessage.user("Hello")).build()));

        assertEquals(502, failure.statusCode());
        assertFalse(failure.getMessage().contains("private oversized error"));
    }

    @Test
    void oversizedRetryDiagnosticsDoNotPreventStreamingStatusRetry() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        RecordingDiagnostics diagnostics = new RecordingDiagnostics();
        startServer(exchange -> {
            if (attempts.incrementAndGet() == 1) {
                respond(exchange, 503, "{\"error\":{\"message\":\"oversized diagnostic body\"}}");
                return;
            }
            respond(exchange, 200, "data: [DONE]\n\n", "text/event-stream");
        });
        AiClient client = clientBuilder(16)
                .payloadDiagnosticsListener(diagnostics)
                .retryPolicy(RetryPolicy.builder()
                        .maxAttempts(2)
                        .initialDelay(Duration.ZERO)
                        .maxDelay(Duration.ZERO)
                        .retryableStatusCodes(Set.of(503))
                        .build())
                .build();

        try (ChatStream stream = client.stream(
                ChatRequest.builder().message(ChatMessage.user("Hello")).build())) {
            assertFalse(stream.iterator().hasNext());
        }

        assertEquals(2, attempts.get());
        assertEquals(0, diagnostics.failurePayloads.get());
    }

    @Test
    void appliesTheSamePerEventLimitToChatAndResponsesStreams() throws Exception {
        startServer(exchange -> respond(
                exchange,
                200,
                "data: private oversized stream event\n\n",
                "text/event-stream"));
        AiClient client = clientBuilder(1024).maxStreamEventBytes(8).build();

        AiStreamEventTooLargeException chatFailure;
        try (ChatStream stream = client.stream(
                ChatRequest.builder().message(ChatMessage.user("Hello")).build())) {
            chatFailure = assertThrows(
                    AiStreamEventTooLargeException.class,
                    () -> stream.iterator().hasNext());
        }
        AiStreamEventTooLargeException responseFailure;
        try (ResponseStream stream = client.streamResponse(
                ResponseRequest.builder().input("Hello").build())) {
            responseFailure = assertThrows(
                    AiStreamEventTooLargeException.class,
                    () -> stream.iterator().hasNext());
        }

        for (AiStreamEventTooLargeException failure : Set.of(chatFailure, responseFailure)) {
            assertEquals(8, failure.maxBytes());
            assertEquals(9, failure.observedBytes());
            assertFalse(failure.getMessage().contains("private"));
        }
    }

    private AiClient client(int maxBytes) {
        return clientBuilder(maxBytes).build();
    }

    private AiClient.Builder clientBuilder(int maxBytes) {
        return AiClient.builder()
                .apiKey("test-key")
                .baseUrl("http://localhost:" + server.getAddress().getPort())
                .defaultModel("test-model")
                .maxBufferedResponseBytes(maxBytes);
    }

    private void startServer(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            try {
                handler.handle(exchange);
            } catch (RuntimeException failure) {
                throw failure;
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        server.start();
    }

    private static void respond(HttpExchange exchange, int statusCode, String body) {
        respond(exchange, statusCode, body, "application/json");
    }

    private static void respond(HttpExchange exchange, int statusCode, String body, String contentType) {
        try {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(statusCode, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static final class RecordingDiagnostics implements AiPayloadDiagnosticsListener {
        private final AtomicInteger failurePayloads = new AtomicInteger();

        @Override
        public void failurePayload(AiPayloadFailureEvent event) {
            failurePayloads.incrementAndGet();
        }
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange exchange) throws Exception;
    }
}
