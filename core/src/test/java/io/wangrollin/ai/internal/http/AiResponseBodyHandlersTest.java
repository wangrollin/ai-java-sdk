package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.error.AiResponseTooLargeException;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Flow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiResponseBodyHandlersTest {
    @Test
    void allowsAChunkedBodyAtTheExactLimit() {
        HttpResponse.BodySubscriber<String> subscriber = subscriber(5, -1);
        RecordingSubscription subscription = new RecordingSubscription();
        subscriber.onSubscribe(subscription);
        subscriber.onNext(List.of(ByteBuffer.wrap("hello".getBytes(StandardCharsets.UTF_8))));
        subscriber.onComplete();

        assertEquals("hello", subscriber.getBody().toCompletableFuture().join());
        assertFalse(subscription.cancelled);
    }

    @Test
    void cancelsIncrementalDeliveryBeforeForwardingAnOversizedChunk() {
        HttpResponse.BodySubscriber<String> subscriber = subscriber(5, -1);
        RecordingSubscription subscription = new RecordingSubscription();
        subscriber.onSubscribe(subscription);
        subscriber.onNext(List.of(
                ByteBuffer.wrap("hel".getBytes(StandardCharsets.UTF_8)),
                ByteBuffer.wrap("lo!".getBytes(StandardCharsets.UTF_8))));

        AiResponseTooLargeException failure = sizeFailure(assertThrows(
                CompletionException.class,
                () -> subscriber.getBody().toCompletableFuture().join()));
        assertTrue(subscription.cancelled);
        assertEquals(5, failure.maxBytes());
        assertEquals(6, failure.observedBytes());
        assertEquals(200, failure.statusCode());
    }

    @Test
    void rejectsAnOversizedDeclaredLengthBeforeRequestingBodyBytes() {
        HttpResponse.BodySubscriber<String> subscriber = subscriber(5, 12);
        RecordingSubscription subscription = new RecordingSubscription();
        subscriber.onSubscribe(subscription);

        AiResponseTooLargeException failure = sizeFailure(assertThrows(
                CompletionException.class,
                () -> subscriber.getBody().toCompletableFuture().join()));
        assertTrue(subscription.cancelled);
        assertEquals(0, subscription.requested);
        assertEquals(12, failure.observedBytes());
    }

    @Test
    void rejectsNonPositiveLimits() {
        assertThrows(IllegalArgumentException.class, () -> AiResponseBodyHandlers.limitedString(0));
        assertThrows(IllegalArgumentException.class, () -> AiResponseBodyHandlers.streaming(-1));
    }

    private static HttpResponse.BodySubscriber<String> subscriber(int limit, long contentLength) {
        Map<String, List<String>> headers = contentLength < 0
                ? Map.of()
                : Map.of("Content-Length", List.of(Long.toString(contentLength)));
        HttpResponse.ResponseInfo info = new TestResponseInfo(HttpHeaders.of(headers, (name, value) -> true));
        return AiResponseBodyHandlers.limitedString(limit).apply(info);
    }

    private static AiResponseTooLargeException sizeFailure(CompletionException failure) {
        Throwable current = failure;
        while (current != null && !(current instanceof AiResponseTooLargeException)) {
            current = current.getCause();
        }
        return assertInstanceOf(AiResponseTooLargeException.class, current);
    }

    private record TestResponseInfo(HttpHeaders headers) implements HttpResponse.ResponseInfo {
        @Override
        public int statusCode() {
            return 200;
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }
    }

    private static final class RecordingSubscription implements Flow.Subscription {
        private long requested;
        private boolean cancelled;

        @Override
        public void request(long count) {
            requested = count;
        }

        @Override
        public void cancel() {
            cancelled = true;
        }
    }
}
