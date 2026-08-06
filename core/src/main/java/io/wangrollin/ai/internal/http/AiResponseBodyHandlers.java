package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.error.AiResponseTooLargeException;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/**
 * Response handlers that bound bodies the SDK must materialize in memory.
 *
 * <p>Non-streaming JSON is rejected while bytes arrive, before the JDK string
 * subscriber can grow beyond the configured limit. Streaming success bodies
 * remain incremental; only their HTTP error bodies receive a bounded wrapper
 * because those errors are later buffered for provider error parsing.
 */
public final class AiResponseBodyHandlers {
    private AiResponseBodyHandlers() {}

    /**
     * Buffers one UTF-8 response string up to the supplied byte limit.
     *
     * @param maxBytes positive byte limit
     * @return bounded response handler
     */
    public static HttpResponse.BodyHandler<String> limitedString(int maxBytes) {
        requirePositive(maxBytes);
        return responseInfo -> {
            long contentLength = contentLength(responseInfo.headers());
            var delegate = HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
            return new LimitingSubscriber<>(
                    delegate,
                    maxBytes,
                    responseInfo.statusCode(),
                    contentLength);
        };
    }

    /**
     * Leaves successful event streams unbounded while limiting buffered error
     * bodies returned for non-2xx statuses.
     *
     * @param maxBytes positive error-body byte limit
     * @return streaming response handler
     */
    public static HttpResponse.BodyHandler<InputStream> streaming(int maxBytes) {
        requirePositive(maxBytes);
        return responseInfo -> HttpResponse.BodySubscribers.mapping(
                HttpResponse.BodySubscribers.ofInputStream(),
                body -> successful(responseInfo.statusCode())
                        ? body
                        : new LimitingInputStream(
                                body,
                                maxBytes,
                                responseInfo.statusCode(),
                                contentLength(responseInfo.headers())));
    }

    private static boolean successful(int statusCode) {
        return statusCode >= 200 && statusCode < 300;
    }

    private static long contentLength(HttpHeaders headers) {
        try {
            return headers.firstValueAsLong("Content-Length").orElse(-1L);
        } catch (NumberFormatException ignored) {
            // An invalid header must not disable incremental byte counting.
            return -1L;
        }
    }

    private static void requirePositive(int maxBytes) {
        if (maxBytes < 1) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
    }

    private static final class LimitingSubscriber<T> implements HttpResponse.BodySubscriber<T> {
        private static final Flow.Subscription NOOP_SUBSCRIPTION = new Flow.Subscription() {
            @Override
            public void request(long count) {}

            @Override
            public void cancel() {}
        };

        private final HttpResponse.BodySubscriber<T> delegate;
        private final int maxBytes;
        private final int statusCode;
        private final long declaredBytes;
        private Flow.Subscription subscription;
        private long observedBytes;
        private boolean done;

        private LimitingSubscriber(
                HttpResponse.BodySubscriber<T> delegate,
                int maxBytes,
                int statusCode,
                long declaredBytes) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
            this.statusCode = statusCode;
            this.declaredBytes = declaredBytes;
        }

        @Override
        public CompletionStage<T> getBody() {
            return delegate.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            if (this.subscription != null) {
                subscription.cancel();
                return;
            }
            this.subscription = subscription;
            if (declaredBytes > maxBytes) {
                done = true;
                // Do not let the delegate request bytes after the header alone
                // proves that the body cannot fit within the local budget.
                delegate.onSubscribe(NOOP_SUBSCRIPTION);
                subscription.cancel();
                delegate.onError(tooLarge(declaredBytes));
                return;
            }
            delegate.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (done) {
                return;
            }
            long nextBytes = observedBytes;
            for (ByteBuffer buffer : buffers) {
                nextBytes = saturatedAdd(nextBytes, buffer.remaining());
            }
            if (nextBytes > maxBytes) {
                done = true;
                subscription.cancel();
                delegate.onError(tooLarge(nextBytes));
                return;
            }
            observedBytes = nextBytes;
            delegate.onNext(buffers);
        }

        @Override
        public void onError(Throwable failure) {
            if (!done) {
                done = true;
                delegate.onError(failure);
            }
        }

        @Override
        public void onComplete() {
            if (!done) {
                done = true;
                delegate.onComplete();
            }
        }

        private AiResponseTooLargeException tooLarge(long bytes) {
            return new AiResponseTooLargeException(statusCode, maxBytes, bytes);
        }

        private static long saturatedAdd(long left, long right) {
            return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
        }
    }

    private static final class LimitingInputStream extends FilterInputStream {
        private final int maxBytes;
        private final int statusCode;
        private final long declaredBytes;
        private long observedBytes;

        private LimitingInputStream(
                InputStream delegate,
                int maxBytes,
                int statusCode,
                long declaredBytes) {
            super(delegate);
            this.maxBytes = maxBytes;
            this.statusCode = statusCode;
            this.declaredBytes = declaredBytes;
        }

        @Override
        public int read() throws IOException {
            rejectDeclaredLength();
            int value = super.read();
            if (value != -1) {
                record(1);
            }
            return value;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            rejectDeclaredLength();
            if (length == 0) {
                return 0;
            }
            // Read at most one byte beyond the remaining budget. That byte is
            // enough to prove overflow without pulling another large chunk.
            long remainingWithSentinel = (long) maxBytes - observedBytes + 1L;
            int boundedLength = (int) Math.min(length, Math.max(1L, remainingWithSentinel));
            int count = super.read(bytes, offset, boundedLength);
            if (count > 0) {
                record(count);
            }
            return count;
        }

        @Override
        public boolean markSupported() {
            // Resetting would make byte accounting ambiguous and is unnecessary
            // for the SDK's one-pass provider error parser.
            return false;
        }

        private void rejectDeclaredLength() {
            if (declaredBytes > maxBytes) {
                reject(declaredBytes);
            }
        }

        private void record(int count) {
            observedBytes += count;
            if (observedBytes > maxBytes) {
                reject(observedBytes);
            }
        }

        private void reject(long bytes) {
            try {
                super.close();
            } catch (IOException ignored) {
                // The typed size failure remains the actionable terminal cause.
            }
            throw new AiResponseTooLargeException(statusCode, maxBytes, bytes);
        }
    }
}
