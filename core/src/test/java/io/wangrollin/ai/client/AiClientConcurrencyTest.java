package io.wangrollin.ai.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatResponse;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.error.AiConcurrencyRejectedException;
import io.wangrollin.ai.error.AiDeadlineExceededException;
import io.wangrollin.ai.event.AiCallEvent;
import io.wangrollin.ai.event.AiCallOutcome;
import io.wangrollin.ai.event.AiEventListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiClientConcurrencyTest {
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void streamRetainsSlotAndQueuedDeadlinePreventsAnotherHttpAttempt() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        CountDownLatch streamStarted = new CountDownLatch(1);
        CountDownLatch finishStream = new CountDownLatch(1);
        RecordingCallListener listener = new RecordingCallListener();
        startServer(exchange -> {
            if (requests.incrementAndGet() == 1) {
                startBlockingStream(exchange, streamStarted, finishStream);
                return;
            }
            respond(exchange, "ok after close");
        });
        AiClient client = clientBuilder()
                .maxConcurrentCalls(1)
                .eventListener(listener)
                .build();
        ChatRequest request = ChatRequest.builder().message(ChatMessage.user("hello")).build();

        try (ChatStream ignored = client.stream(request)) {
            assertTrue(streamStarted.await(2, TimeUnit.SECONDS));
            AiCallOptions queuedOptions = AiCallOptions.builder()
                    .totalTimeout(Duration.ofMillis(100))
                    .build();

            assertThrows(AiDeadlineExceededException.class, () -> client.chat(request, queuedOptions));
            assertEquals(1, requests.get());
            AiCallEvent queuedCall = listener.calls.stream()
                    .filter(event -> event.outcome() == AiCallOutcome.DEADLINE_EXCEEDED)
                    .findFirst()
                    .orElseThrow();
            assertTrue(queuedCall.queued());
            assertTrue(queuedCall.queueDuration().compareTo(Duration.ZERO) > 0);
            assertTrue(queuedCall.duration().compareTo(queuedCall.queueDuration()) >= 0);
        } finally {
            finishStream.countDown();
        }

        ChatResponse response = client.chat(request);
        assertEquals("ok after close", response.text());
        assertEquals(2, requests.get());
    }

    @Test
    void fullBoundedQueueRejectsBeforeTransportAndEmitsLogicalOutcome() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        CountDownLatch streamStarted = new CountDownLatch(1);
        CountDownLatch finishStream = new CountDownLatch(1);
        RecordingCallListener listener = new RecordingCallListener();
        startServer(exchange -> {
            requests.incrementAndGet();
            startBlockingStream(exchange, streamStarted, finishStream);
        });
        AiClient client = clientBuilder()
                .maxConcurrentCalls(1)
                .maxQueuedCalls(0)
                .eventListener(listener)
                .build();
        ChatRequest request = ChatRequest.builder().message(ChatMessage.user("hello")).build();

        try (ChatStream ignored = client.stream(request)) {
            assertTrue(streamStarted.await(2, TimeUnit.SECONDS));

            AiConcurrencyRejectedException failure = assertThrows(
                    AiConcurrencyRejectedException.class,
                    () -> client.chat(request));

            assertTrue(failure.getMessage().contains("concurrency queue is full"));
            assertEquals(1, requests.get());
            AiCallEvent rejected = listener.calls.stream()
                    .filter(event -> event.outcome() == AiCallOutcome.CONCURRENCY_REJECTED)
                    .findFirst()
                    .orElseThrow();
            assertFalse(rejected.queued());
            assertEquals(Duration.ZERO, rejected.queueDuration());
        } finally {
            finishStream.countDown();
        }
    }

    @Test
    void rejectsInvalidConcurrencyLimits() {
        IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> clientBuilder().maxConcurrentCalls(0).build());

        assertEquals("maxConcurrentCalls must be positive", failure.getMessage());
        assertEquals(
                "maxQueuedCalls must not be negative",
                assertThrows(IllegalArgumentException.class, () ->
                        clientBuilder()
                                .maxConcurrentCalls(1)
                                .maxQueuedCalls(-1)
                                .build()).getMessage());
        assertEquals(
                "maxQueuedCalls requires maxConcurrentCalls",
                assertThrows(IllegalArgumentException.class, () ->
                        clientBuilder().maxQueuedCalls(1).build()).getMessage());
    }

    private AiClient.Builder clientBuilder() {
        String baseUrl = server == null
                ? "http://localhost"
                : "http://localhost:" + server.getAddress().getPort();
        return AiClient.builder()
                .apiKey("test-key")
                .baseUrl(baseUrl)
                .defaultModel("test-model")
                .timeout(Duration.ofSeconds(5));
    }

    private void startServer(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            try {
                handler.handle(exchange);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                exchange.close();
            }
        });
        server.start();
    }

    private static void startBlockingStream(
            HttpExchange exchange,
            CountDownLatch streamStarted,
            CountDownLatch finishStream) throws IOException, InterruptedException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        try (var body = exchange.getResponseBody()) {
            body.write("data: {\"choices\":[{\"delta\":{\"content\":\"open\"}}]}\n\n"
                    .getBytes(StandardCharsets.UTF_8));
            body.flush();
            streamStarted.countDown();
            finishStream.await(2, TimeUnit.SECONDS);
        } catch (IOException ignored) {
            // Closing the client stream may close the socket before this test
            // handler finishes; the permit behavior is already established.
        } finally {
            exchange.close();
        }
    }

    private static void respond(HttpExchange exchange, String text) throws IOException {
        byte[] body = ("{\"choices\":[{\"message\":{\"content\":\"" + text + "\"}}]}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException, InterruptedException;
    }

    private static final class RecordingCallListener implements AiEventListener {
        private final CopyOnWriteArrayList<AiCallEvent> calls = new CopyOnWriteArrayList<>();

        @Override
        public void callCompleted(AiCallEvent event) {
            calls.add(event);
        }
    }
}
