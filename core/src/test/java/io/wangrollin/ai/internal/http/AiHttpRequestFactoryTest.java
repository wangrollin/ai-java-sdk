package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.error.AiRequestTooLargeException;
import io.wangrollin.ai.internal.provider.ProviderRequestSpec;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AiHttpRequestFactoryTest {
    @Test
    void countsTheSameUtf8BytesPublishedByTheJdk() {
        String body = "aé😀" + Character.toString('\ud800');
        int encodedBytes = body.getBytes(StandardCharsets.UTF_8).length;
        ProviderRequestSpec providerRequest = new ProviderRequestSpec(
                "chat", "/chat/completions", "test-model", true,
                Map.of("Authorization", "Bearer {apiKey}"), body);
        AiHttpRequestFactory factory = factory(encodedBytes);

        HttpRequest request = factory.create(providerRequest);

        assertEquals(encodedBytes, AiHttpRequestFactory.utf8Length(body));
        assertEquals(encodedBytes, request.bodyPublisher().orElseThrow().contentLength());
        assertEquals("https://example.test/v1/chat/completions", request.uri().toString());
        assertEquals("POST", request.method());
        assertEquals(Duration.ofSeconds(1), request.timeout().orElseThrow());
        assertEquals("application/json", request.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("Bearer test-key", request.headers().firstValue("Authorization").orElseThrow());
        assertEquals("text/event-stream", request.headers().firstValue("Accept").orElseThrow());
    }

    @Test
    void rejectsBeforeCreatingTransportBytesAndKeepsBodyOutOfTheFailure() {
        String body = "private prompt 😀";
        AiHttpRequestFactory factory = factory(4);

        AiRequestTooLargeException failure = assertThrows(
                AiRequestTooLargeException.class,
                () -> factory.create(new ProviderRequestSpec(
                        "chat", "/chat/completions", "test-model", false, body)));

        assertEquals(4, failure.maxBytes());
        assertEquals(body.getBytes(StandardCharsets.UTF_8).length, failure.observedBytes());
        assertFalse(failure.getMessage().contains("private prompt"));
    }

    private static AiHttpRequestFactory factory(int maxRequestBytes) {
        return new AiHttpRequestFactory(
                "test-key",
                URI.create("https://example.test/v1/"),
                Duration.ofSeconds(1),
                maxRequestBytes);
    }
}
