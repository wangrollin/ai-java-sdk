package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.chat.ChatDelta;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiCancellationTokenSource;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiDeadlineExceededException;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.error.AiStreamIdleTimeoutException;
import io.wangrollin.ai.response.ResponseDelta;
import io.wangrollin.ai.response.ResponseStream;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiControlledInputStreamTest {
    @Test
    void cancellationClosesBlockedChatStreamAndPreservesFailureType() throws Exception {
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        AiCallOptions options = AiCallOptions.builder()
                .streamIdleTimeout(Duration.ofSeconds(1))
                .cancellationToken(cancellation.token())
                .build();
        BlockingInputStream body = new BlockingInputStream();
        List<AiException> failures = new ArrayList<>();
        AiCallControl control = AiCallControl.start(options);
        ChatStream stream = new ChatStream(
                new AiControlledInputStream(body, control, "Streaming chat request"),
                data -> new ChatDelta(data, null),
                failures::add);
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try (stream) {
            Future<Boolean> reading = worker.submit(() -> stream.iterator().hasNext());
            assertTrue(body.awaitRead());

            cancellation.cancel();
            ExecutionException failure = assertThrows(ExecutionException.class, reading::get);

            assertInstanceOf(AiCallCancelledException.class, failure.getCause());
            assertTrue(body.closed());
            assertEquals(1, failures.size());
            assertInstanceOf(AiCallCancelledException.class, failures.get(0));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void deadlineClosesBlockedResponseStreamAndPreservesFailureType() throws Exception {
        AiCallOptions options = AiCallOptions.builder()
                .totalTimeout(Duration.ofMillis(100))
                .streamIdleTimeout(Duration.ofSeconds(1))
                .build();
        BlockingInputStream body = new BlockingInputStream();
        List<AiException> failures = new ArrayList<>();
        AiCallControl control = AiCallControl.start(options);
        ResponseStream stream = new ResponseStream(
                new AiControlledInputStream(body, control, "Streaming response request"),
                data -> new ResponseDelta(data, false),
                failures::add);
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try (stream) {
            Future<Boolean> reading = worker.submit(() -> stream.iterator().hasNext());
            assertTrue(body.awaitRead());
            ExecutionException failure = assertThrows(ExecutionException.class, reading::get);

            assertInstanceOf(AiDeadlineExceededException.class, failure.getCause());
            assertTrue(body.closed());
            assertEquals(1, failures.size());
            assertInstanceOf(AiDeadlineExceededException.class, failures.get(0));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void idleTimeoutClosesBlockedChatStreamAndPreservesFailureType() throws Exception {
        AiCallOptions options = AiCallOptions.builder()
                .totalTimeout(Duration.ofSeconds(1))
                .streamIdleTimeout(Duration.ofMillis(100))
                .build();
        BlockingInputStream body = new BlockingInputStream();
        List<AiException> failures = new ArrayList<>();
        AiCallControl control = AiCallControl.start(options);
        ChatStream stream = new ChatStream(
                new AiControlledInputStream(body, control, "Streaming chat request"),
                data -> new ChatDelta(data, null),
                failures::add);
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try (stream) {
            Future<Boolean> reading = worker.submit(() -> stream.iterator().hasNext());
            assertTrue(body.awaitRead());
            ExecutionException failure = assertThrows(ExecutionException.class, reading::get);

            assertInstanceOf(AiStreamIdleTimeoutException.class, failure.getCause());
            assertTrue(body.closed());
            assertEquals(1, failures.size());
            assertInstanceOf(AiStreamIdleTimeoutException.class, failures.get(0));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void idleTimeoutDoesNotCountCallerTimeBetweenReads() throws Exception {
        AiCallOptions options = AiCallOptions.builder()
                .streamIdleTimeout(Duration.ofMillis(50))
                .build();
        AiCallControl control = AiCallControl.start(options);

        try (AiControlledInputStream stream = new AiControlledInputStream(
                new ByteArrayInputStream(new byte[] {42}),
                control,
                "Streaming chat request")) {
            // The idle budget is deliberately scoped to a blocked body read.
            // Slow application work between deltas must not close the stream.
            Thread.sleep(150);

            assertEquals(42, stream.read());
        }
    }

    @Test
    void explicitCloseDisarmsCallControlsWithoutReportingFailure() {
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        AiCallOptions options = AiCallOptions.builder()
                .totalTimeout(Duration.ofSeconds(1))
                .streamIdleTimeout(Duration.ofSeconds(1))
                .cancellationToken(cancellation.token())
                .build();
        List<AiException> failures = new ArrayList<>();
        AiCallControl control = AiCallControl.start(options);
        ChatStream stream = new ChatStream(
                new AiControlledInputStream(
                        new ByteArrayInputStream("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8)),
                        control,
                        "Streaming chat request"),
                data -> new ChatDelta(data, null),
                failures::add);

        stream.close();
        cancellation.cancel();

        assertEquals(0, failures.size());
    }

    @Test
    void explicitCloseReportsDelegateFailureAfterAlwaysRunCleanup() {
        AiCallControl control = AiCallControl.start(AiCallOptions.none());
        List<String> order = new ArrayList<>();
        List<IOException> completionFailures = new ArrayList<>();
        InputStream failingBody = new ByteArrayInputStream(new byte[0]) {
            @Override
            public void close() throws IOException {
                throw new IOException("close failed");
            }
        };
        AiControlledInputStream stream = new AiControlledInputStream(
                failingBody,
                control,
                "Streaming chat request",
                () -> order.add("cleanup"),
                failure -> {
                    order.add("completion");
                    completionFailures.add(failure);
                });

        IOException failure = assertThrows(IOException.class, stream::close);

        assertEquals("close failed", failure.getMessage());
        assertEquals(List.of("cleanup", "completion"), order);
        assertEquals(List.of(failure), completionFailures);
    }

    @Test
    void cancellationRemainsVisibleWhenClosingDelegateReturnsEndOfStream() throws Exception {
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        AiCallOptions options = AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build();
        EndOfStreamOnCloseInputStream body = new EndOfStreamOnCloseInputStream();
        AiCallControl control = AiCallControl.start(options);
        AiControlledInputStream stream = new AiControlledInputStream(
                body,
                control,
                "Streaming chat request");
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try (stream) {
            Future<Integer> reading = worker.submit(() -> {
                return stream.read();
            });
            assertTrue(body.awaitRead());

            cancellation.cancel();
            ExecutionException failure = assertThrows(ExecutionException.class, reading::get);

            assertInstanceOf(AiCallCancelledException.class, failure.getCause());
            assertTrue(body.closed());
        } finally {
            worker.shutdownNow();
        }
    }

    private static final class BlockingInputStream extends InputStream {
        private final CountDownLatch readStarted = new CountDownLatch(1);
        private final CountDownLatch closeRequested = new CountDownLatch(1);
        private volatile boolean closed;

        @Override
        public int read() throws IOException {
            return blockingRead();
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            return blockingRead();
        }

        @Override
        public void close() {
            closed = true;
            closeRequested.countDown();
        }

        private int blockingRead() throws IOException {
            readStarted.countDown();
            try {
                if (!closeRequested.await(2, TimeUnit.SECONDS)) {
                    throw new IOException("test stream was not closed");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("test stream was interrupted", e);
            }
            throw new IOException("stream closed");
        }

        private boolean awaitRead() throws InterruptedException {
            return readStarted.await(2, TimeUnit.SECONDS);
        }

        private boolean closed() {
            return closed;
        }
    }

    private static final class EndOfStreamOnCloseInputStream extends InputStream {
        private final CountDownLatch readStarted = new CountDownLatch(1);
        private final CountDownLatch closeRequested = new CountDownLatch(1);
        private volatile boolean closed;

        @Override
        public int read() throws IOException {
            readStarted.countDown();
            try {
                if (!closeRequested.await(2, TimeUnit.SECONDS)) {
                    throw new IOException("test stream was not closed");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("test stream was interrupted", e);
            }
            return -1;
        }

        @Override
        public void close() {
            closed = true;
            closeRequested.countDown();
        }

        private boolean awaitRead() throws InterruptedException {
            return readStarted.await(2, TimeUnit.SECONDS);
        }

        private boolean closed() {
            return closed;
        }
    }
}
