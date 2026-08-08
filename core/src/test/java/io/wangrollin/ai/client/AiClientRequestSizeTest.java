package io.wangrollin.ai.client;

import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.diagnostic.AiPayloadDiagnosticsListener;
import io.wangrollin.ai.diagnostic.AiPayloadRequestEvent;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.error.AiRequestTooLargeException;
import io.wangrollin.ai.event.AiCallEvent;
import io.wangrollin.ai.event.AiCallOutcome;
import io.wangrollin.ai.event.AiEventListener;
import io.wangrollin.ai.event.AiRequestEvent;
import io.wangrollin.ai.response.ResponseRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiClientRequestSizeTest {
    @Test
    void rejectsNonPositiveRequestLimit() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> AiClient.builder()
                .apiKey("test-key")
                .baseUrl("http://localhost")
                .defaultModel("test-model")
                .maxRequestBytes(0)
                .build());

        assertTrue(failure.getMessage().contains("maxRequestBytes"));
    }

    @Test
    void appliesOneContentSafeLimitBeforeTransportAcrossEveryApi() {
        RecordingListener listener = new RecordingListener();
        AtomicInteger payloadDiagnostics = new AtomicInteger();
        AiClient client = AiClient.builder()
                .apiKey("test-key")
                // No network endpoint is needed: every request must be rejected
                // while the adapter-produced body is still local.
                .baseUrl("https://example.invalid/v1")
                .defaultModel("test-model")
                .maxRequestBytes(1)
                .eventListener(listener)
                .payloadDiagnosticsListener(new AiPayloadDiagnosticsListener() {
                    @Override
                    public void requestPayload(AiPayloadRequestEvent event) {
                        payloadDiagnostics.incrementAndGet();
                    }
                })
                .build();
        ChatRequest chat = ChatRequest.builder()
                .message(ChatMessage.user("private chat prompt"))
                .build();
        ResponseRequest response = ResponseRequest.builder().input("private response input").build();
        EmbeddingRequest embedding = EmbeddingRequest.builder().input("private embedding input").build();

        List<AiRequestTooLargeException> failures = List.of(
                assertThrows(AiRequestTooLargeException.class, () -> client.chat(chat)),
                assertThrows(AiRequestTooLargeException.class, () -> client.stream(chat)),
                assertThrows(AiRequestTooLargeException.class, () -> client.respond(response)),
                assertThrows(AiRequestTooLargeException.class, () -> client.streamResponse(response)),
                assertThrows(AiRequestTooLargeException.class, () -> client.embed(embedding)));

        assertEquals(0, listener.attempts.get());
        assertEquals(0, payloadDiagnostics.get());
        assertEquals(5, listener.calls.size());
        assertTrue(listener.calls.stream().allMatch(event -> event.outcome() == AiCallOutcome.FAILED));
        for (AiRequestTooLargeException failure : failures) {
            assertEquals(1, failure.maxBytes());
            assertTrue(failure.observedBytes() > failure.maxBytes());
            assertNull(failure.statusCode());
            assertNull(failure.error());
            assertFalse(failure.getMessage().contains("private"));
        }
    }

    private static final class RecordingListener implements AiEventListener {
        private final AtomicInteger attempts = new AtomicInteger();
        private final CopyOnWriteArrayList<AiCallEvent> calls = new CopyOnWriteArrayList<>();

        @Override
        public void requestStarted(AiRequestEvent event) {
            attempts.incrementAndGet();
        }

        @Override
        public void callCompleted(AiCallEvent event) {
            calls.add(event);
        }
    }
}
