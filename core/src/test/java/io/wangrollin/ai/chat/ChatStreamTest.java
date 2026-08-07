package io.wangrollin.ai.chat;

import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.error.AiStreamEventTooLargeException;
import io.wangrollin.ai.internal.openai.OpenAiChatCodec;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatStreamTest {
    private static final OpenAiChatCodec OPEN_AI_CODEC = new OpenAiChatCodec();

    @Test
    void closesStreamInput() {
        CloseTrackingInputStream inputStream = new CloseTrackingInputStream("""
                data: [DONE]

                """);
        ChatStream stream = new ChatStream(inputStream, OPEN_AI_CODEC::parseStreamDelta);

        stream.close();

        assertTrue(inputStream.closed());
    }

    @Test
    void closeIsIdempotentAndStopsIteration() {
        CloseTrackingInputStream inputStream = new CloseTrackingInputStream("""
                data: {"choices":[{"delta":{"content":"ignored"},"finish_reason":null}]}

                """);
        ChatStream stream = new ChatStream(inputStream, OPEN_AI_CODEC::parseStreamDelta);

        stream.close();
        stream.close();

        assertTrue(inputStream.closed());
        assertFalse(stream.iterator().hasNext());
    }

    @Test
    void readFailureClosesStreamAndReportsFailure() {
        FailingInputStream inputStream = new FailingInputStream(true);
        List<AiException> failures = new ArrayList<>();
        ChatStream stream = new ChatStream(inputStream, OPEN_AI_CODEC::parseStreamDelta, failures::add);

        AiException exception = assertThrows(AiException.class, () -> stream.iterator().hasNext());

        assertTrue(inputStream.closed());
        assertEquals("Failed to read chat stream", exception.getMessage());
        assertEquals(1, failures.size());
        assertSame(exception, failures.get(0));
        assertEquals(1, exception.getSuppressed().length);
        assertEquals("Failed to close chat stream", exception.getSuppressed()[0].getMessage());
    }

    @Test
    void parseFailureClosesStreamAndReportsFailure() {
        CloseFailingInputStream inputStream = new CloseFailingInputStream("""
                data: {"choices":[

                """);
        List<AiException> failures = new ArrayList<>();
        ChatStream stream = new ChatStream(inputStream, OPEN_AI_CODEC::parseStreamDelta, failures::add);

        AiException exception = assertThrows(AiException.class, () -> stream.iterator().hasNext());

        assertTrue(inputStream.closed());
        assertEquals(1, failures.size());
        assertSame(exception, failures.get(0));
        assertEquals(1, exception.getSuppressed().length);
        assertEquals("Failed to close chat stream", exception.getSuppressed()[0].getMessage());
    }

    @Test
    void rejectsOversizedUtf8EventBeforeParsingAndReportsSafely() {
        CloseTrackingInputStream inputStream = new CloseTrackingInputStream("data: 密\n\n");
        List<AiException> failures = new ArrayList<>();
        AtomicBoolean parsed = new AtomicBoolean();
        ChatStream stream = new ChatStream(inputStream, (event, data) -> {
            parsed.set(true);
            return new ChatDelta(data, null);
        }, failures::add, 8);

        AiStreamEventTooLargeException failure = assertThrows(
                AiStreamEventTooLargeException.class,
                () -> stream.iterator().hasNext());

        assertEquals(8, failure.maxBytes());
        assertEquals(9, failure.observedBytes());
        assertFalse(failure.getMessage().contains("密"));
        assertFalse(parsed.get());
        assertTrue(inputStream.closed());
        assertEquals(List.of(failure), failures);
    }

    @Test
    void resetsEventLimitAcrossACompleteLongRunningStream() {
        byte[] input = "data: a\n\ndata: b\n\ndata: c\n\n".getBytes(StandardCharsets.UTF_8);
        ChatStream stream = new ChatStream(
                new ByteArrayInputStream(input),
                (event, data) -> new ChatDelta(data, null),
                failure -> {
                },
                7);

        List<String> values = new ArrayList<>();
        for (ChatDelta delta : stream) {
            values.add(delta.text());
        }

        assertEquals(List.of("a", "b", "c"), values);
        assertTrue(input.length > 7);
    }

    @Test
    void preservesNamedMultilineEventsWithCrLfFraming() {
        byte[] input = ("event: custom\r\n"
                + "data: first\r\n"
                + "data: second\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        ChatStream stream = new ChatStream(
                new ByteArrayInputStream(input),
                (event, data) -> {
                    assertEquals("custom", event);
                    return new ChatDelta(data, null);
                },
                failure -> {
                },
                64);

        assertEquals("first\nsecond", stream.iterator().next().text());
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

    private static final class CloseFailingInputStream extends ByteArrayInputStream {
        private boolean closed;

        private CloseFailingInputStream(String value) {
            super(value.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() throws IOException {
            closed = true;
            throw new IOException("close failed");
        }

        private boolean closed() {
            return closed;
        }
    }

    private static final class FailingInputStream extends InputStream {
        private final boolean failOnClose;
        private boolean closed;

        private FailingInputStream(boolean failOnClose) {
            this.failOnClose = failOnClose;
        }

        @Override
        public int read() throws IOException {
            throw new IOException("read failed");
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            throw new IOException("read failed");
        }

        @Override
        public void close() throws IOException {
            closed = true;
            if (failOnClose) {
                throw new IOException("close failed");
            }
        }

        private boolean closed() {
            return closed;
        }
    }
}
