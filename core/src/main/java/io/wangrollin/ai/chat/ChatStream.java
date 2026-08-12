package io.wangrollin.ai.chat;

import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.internal.control.AiOutputLimit;
import io.wangrollin.ai.internal.sse.SseEventReader;

import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Auto-closeable iterator over OpenAI-compatible server-sent chat events.
 *
 * <p>Callers should consume this type with try-with-resources so the underlying
 * HTTP response body is closed even when stream parsing fails midway.
 */
public final class ChatStream implements AutoCloseable, Iterable<ChatDelta> {
    private final SseEventReader reader;
    private final BiFunction<String, String, ChatDelta> deltaParser;
    private final Consumer<AiException> failureListener;
    private final AiOutputLimit outputLimit;
    private boolean closed;

    /**
     * Creates a stream backed by an input body and provider-specific delta parser.
     *
     * @param inputStream raw server-sent event response body
     * @param deltaParser parser for each non-empty {@code data:} value
     */
    public ChatStream(InputStream inputStream, Function<String, ChatDelta> deltaParser) {
        this(inputStream, (event, data) -> deltaParser.apply(data), failure -> {
        });
    }

    /**
     * Creates a stream with a failure callback used by transports to emit diagnostics
     * when lazy stream consumption fails after the HTTP request has succeeded.
     *
     * @param inputStream raw server-sent event response body
     * @param deltaParser parser for each non-empty {@code data:} value
     * @param failureListener callback for stream read or parse failures
     */
    public ChatStream(
            InputStream inputStream,
            Function<String, ChatDelta> deltaParser,
            Consumer<AiException> failureListener) {
        this(inputStream, (event, data) -> deltaParser.apply(data), failureListener);
    }

    /**
     * Creates a stream with a parser that can inspect both the SSE event name
     * and data payload. OpenAI-compatible streams usually omit event names,
     * while Anthropic streams use them to identify text, stop, and ping events.
     *
     * @param inputStream raw server-sent event response body
     * @param deltaParser parser for each completed SSE event
     * @param failureListener callback for stream read or parse failures
     */
    public ChatStream(
            InputStream inputStream,
            BiFunction<String, String, ChatDelta> deltaParser,
            Consumer<AiException> failureListener) {
        this(inputStream, deltaParser, failureListener, SseEventReader.DEFAULT_MAX_EVENT_BYTES);
    }

    /**
     * Creates a stream that rejects an individual SSE event before its field
     * data can grow beyond the configured byte ceiling.
     *
     * @param inputStream raw server-sent event response body
     * @param deltaParser parser for each completed SSE event
     * @param failureListener callback for stream read or parse failures
     * @param maxEventBytes positive per-event byte limit
     */
    public ChatStream(
            InputStream inputStream,
            BiFunction<String, String, ChatDelta> deltaParser,
            Consumer<AiException> failureListener,
            int maxEventBytes) {
        this(inputStream, deltaParser, failureListener, maxEventBytes, 0);
    }

    /**
     * Creates a stream that rejects both oversized individual SSE events and
     * optionally oversized cumulative generated output. A non-positive output
     * limit preserves the historical unlimited-output behavior.
     *
     * @param inputStream raw server-sent event response body
     * @param deltaParser parser for each completed SSE event
     * @param failureListener callback for stream read or parse failures
     * @param maxEventBytes positive per-event byte limit
     * @param maxOutputBytes optional cumulative output byte limit; non-positive disables it
     */
    public ChatStream(
            InputStream inputStream,
            BiFunction<String, String, ChatDelta> deltaParser,
            Consumer<AiException> failureListener,
            int maxEventBytes,
            long maxOutputBytes) {
        this.reader = new SseEventReader(
                Objects.requireNonNull(inputStream, "inputStream must not be null"),
                maxEventBytes);
        this.deltaParser = Objects.requireNonNull(deltaParser, "deltaParser must not be null");
        this.failureListener = Objects.requireNonNull(failureListener, "failureListener must not be null");
        this.outputLimit = maxOutputBytes < 1 ? null : AiOutputLimit.of(maxOutputBytes);
    }

    /**
     * Returns a lazy iterator that reads deltas from the response body on demand.
     *
     * @return iterator over parsed streaming deltas
     */
    @Override
    public Iterator<ChatDelta> iterator() {
        return new Iterator<>() {
            private ChatDelta next;
            private boolean fetched;

            @Override
            public boolean hasNext() {
                fetchNext();
                return next != null;
            }

            @Override
            public ChatDelta next() {
                fetchNext();
                if (next == null) {
                    throw new NoSuchElementException();
                }
                ChatDelta current = next;
                next = null;
                fetched = false;
                return current;
            }

            private void fetchNext() {
                if (fetched) {
                    return;
                }
                next = readNextDelta();
                fetched = true;
            }
        };
    }

    /**
     * Closes the response body backing this stream.
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            reader.close();
        } catch (IOException e) {
            throw new AiException("Failed to close chat stream", e);
        }
    }

    private ChatDelta readNextDelta() {
        if (closed) {
            return null;
        }
        try {
            SseEventReader.Event event;
            while ((event = reader.readEvent()) != null) {
                ChatDelta delta = parseBufferedDelta(event.name(), event.data());
                if (closed) {
                    return null;
                }
                if (delta != null) {
                    if (outputLimit != null) {
                        outputLimit.count(delta);
                    }
                    return delta;
                }
            }
            close();
            return null;
        } catch (IOException e) {
            AiException exception = new AiException("Failed to read chat stream", e);
            reportAndClose(exception);
            throw exception;
        } catch (AiException e) {
            // Controlled response bodies use SDK exceptions to preserve the
            // distinction among cancellation, total deadline, and stream idle timeout.
            reportAndClose(e);
            throw e;
        }
    }

    private ChatDelta parseBufferedDelta(String event, String data) {
        if (data.isEmpty()) {
            return null;
        }
        if ("[DONE]".equals(data)) {
            close();
            return null;
        }
        ChatDelta delta = parseDelta(event, data);
        if (!delta.text().isEmpty() || delta.finishReason() != null || !delta.toolCalls().isEmpty()) {
            return delta;
        }
        return null;
    }

    private ChatDelta parseDelta(String event, String data) {
        return deltaParser.apply(event, data);
    }

    private void reportAndClose(AiException failure) {
        try {
            // Notify before close so transport-owned listeners can classify
            // the logical call, while finally still guarantees body cleanup.
            failureListener.accept(failure);
        } finally {
            closeAfterFailure(failure);
        }
    }

    private void closeAfterFailure(AiException original) {
        try {
            close();
        } catch (AiException closeFailure) {
            // Preserve the stream read/parse failure as the primary signal and
            // keep any cleanup problem available for diagnostics.
            original.addSuppressed(closeFailure);
        }
    }
}
