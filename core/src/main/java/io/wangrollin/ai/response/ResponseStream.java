package io.wangrollin.ai.response;

import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.internal.control.AiOutputLimit;
import io.wangrollin.ai.internal.sse.SseEventReader;

import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Auto-closeable iterator over OpenAI-compatible Responses API stream events.
 */
public final class ResponseStream implements AutoCloseable, Iterable<ResponseDelta> {
    private final SseEventReader reader;
    private final Function<String, ResponseDelta> deltaParser;
    private final Consumer<AiException> failureListener;
    private final AiOutputLimit outputLimit;
    private boolean closed;

    public ResponseStream(InputStream inputStream, Function<String, ResponseDelta> deltaParser) {
        this(inputStream, deltaParser, failure -> {
        });
    }

    public ResponseStream(
            InputStream inputStream,
            Function<String, ResponseDelta> deltaParser,
            Consumer<AiException> failureListener) {
        this(inputStream, deltaParser, failureListener, SseEventReader.DEFAULT_MAX_EVENT_BYTES);
    }

    /**
     * Creates a response stream with a positive per-event byte ceiling.
     *
     * @param inputStream raw server-sent event response body
     * @param deltaParser parser for each completed event data value
     * @param failureListener callback for stream read or parse failures
     * @param maxEventBytes positive per-event byte limit
     */
    public ResponseStream(
            InputStream inputStream,
            Function<String, ResponseDelta> deltaParser,
            Consumer<AiException> failureListener,
            int maxEventBytes) {
        this(inputStream, deltaParser, failureListener, maxEventBytes, 0);
    }

    /**
     * Creates a response stream with an event ceiling and an optional
     * cumulative generated-output ceiling. A non-positive output limit keeps
     * output unlimited for direct stream construction and existing clients.
     *
     * @param inputStream raw server-sent event response body
     * @param deltaParser parser for each completed event data value
     * @param failureListener callback for stream read or parse failures
     * @param maxEventBytes positive per-event byte limit
     * @param maxOutputBytes optional cumulative output byte limit; non-positive disables it
     */
    public ResponseStream(
            InputStream inputStream,
            Function<String, ResponseDelta> deltaParser,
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

    @Override
    public Iterator<ResponseDelta> iterator() {
        return new Iterator<>() {
            private ResponseDelta next;
            private boolean fetched;

            @Override
            public boolean hasNext() {
                fetchNext();
                return next != null;
            }

            @Override
            public ResponseDelta next() {
                fetchNext();
                if (next == null) {
                    throw new NoSuchElementException();
                }
                ResponseDelta current = next;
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

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            reader.close();
        } catch (IOException e) {
            throw new AiException("Failed to close response stream", e);
        }
    }

    private ResponseDelta readNextDelta() {
        if (closed) {
            return null;
        }
        try {
            SseEventReader.Event event;
            while ((event = reader.readEvent()) != null) {
                String data = event.data();
                if (data.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(data)) {
                    close();
                    return null;
                }
                ResponseDelta delta = parseDelta(data);
                if (delta.done()) {
                    close();
                    return null;
                }
                if (!delta.text().isEmpty() || !delta.toolCalls().isEmpty()) {
                    if (outputLimit != null) {
                        outputLimit.count(delta);
                    }
                    return delta;
                }
            }
            close();
            return null;
        } catch (IOException e) {
            AiException exception = new AiException("Failed to read response stream", e);
            reportAndClose(exception);
            throw exception;
        } catch (AiException e) {
            reportAndClose(e);
            throw e;
        }
    }

    private ResponseDelta parseDelta(String data) {
        return deltaParser.apply(data);
    }

    private void reportAndClose(AiException failure) {
        try {
            failureListener.accept(failure);
        } finally {
            closeAfterFailure(failure);
        }
    }

    private void closeAfterFailure(AiException original) {
        try {
            close();
        } catch (AiException closeFailure) {
            original.addSuppressed(closeFailure);
        }
    }
}
