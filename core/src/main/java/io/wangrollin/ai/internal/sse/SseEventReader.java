package io.wangrollin.ai.internal.sse;

import io.wangrollin.ai.error.AiStreamEventTooLargeException;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Incremental UTF-8 server-sent event reader with a per-event byte ceiling.
 *
 * <p>Reading bytes before creating Java strings is important here: checking a
 * {@code BufferedReader.readLine()} result would already have allocated an
 * arbitrarily large provider line. The limit counts SSE field bytes across one
 * event, resets at each blank-line boundary, and never caps the whole stream.
 */
public final class SseEventReader implements Closeable {
    /** Conservative default that still leaves ample room for large tool arguments. */
    public static final int DEFAULT_MAX_EVENT_BYTES = 1024 * 1024;

    private final BufferedInputStream input;
    private final int maxEventBytes;
    private boolean skipLineFeed;

    /**
     * Creates a bounded event reader.
     *
     * @param input raw SSE response body
     * @param maxEventBytes positive maximum field bytes in one event
     */
    public SseEventReader(InputStream input, int maxEventBytes) {
        Objects.requireNonNull(input, "input must not be null");
        if (maxEventBytes < 1) {
            throw new IllegalArgumentException("maxEventBytes must be positive");
        }
        this.input = new BufferedInputStream(input);
        this.maxEventBytes = maxEventBytes;
    }

    /**
     * Reads the next complete event, ignoring empty separators between events.
     *
     * @return next event, or {@code null} at end of input
     * @throws IOException when the response body cannot be read
     */
    public Event readEvent() throws IOException {
        String eventName = null;
        StringBuilder data = new StringBuilder();
        boolean hasData = false;
        boolean hasFields = false;
        int eventBytes = 0;

        while (true) {
            byte[] lineBytes = readLine(eventBytes);
            if (lineBytes == null) {
                return hasFields ? new Event(eventName, data.toString()) : null;
            }
            if (lineBytes.length == 0) {
                if (hasFields) {
                    return new Event(eventName, data.toString());
                }
                continue;
            }

            eventBytes += lineBytes.length;
            hasFields = true;
            String line = new String(lineBytes, StandardCharsets.UTF_8);
            if (line.startsWith(":")) {
                continue;
            }

            int separator = line.indexOf(':');
            String field = separator < 0 ? line : line.substring(0, separator);
            String value = separator < 0 ? "" : line.substring(separator + 1).trim();
            if ("event".equals(field)) {
                eventName = value;
            } else if ("data".equals(field)) {
                if (hasData) {
                    data.append('\n');
                }
                data.append(value);
                hasData = true;
            }
        }
    }

    @Override
    public void close() throws IOException {
        input.close();
    }

    private byte[] readLine(int eventBytes) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(
                Math.min(128, Math.max(1, maxEventBytes - eventBytes)));
        boolean observedContent = false;
        while (true) {
            int next = readByte();
            if (next < 0) {
                return observedContent ? line.toByteArray() : null;
            }
            if (next == '\n') {
                return line.toByteArray();
            }
            if (next == '\r') {
                // A following LF belongs to the same line terminator and is
                // discarded on the next read without entering the event count.
                skipLineFeed = true;
                return line.toByteArray();
            }
            observedContent = true;
            long observedBytes = (long) eventBytes + line.size() + 1;
            if (observedBytes > maxEventBytes) {
                throw new AiStreamEventTooLargeException(maxEventBytes, observedBytes);
            }
            line.write(next);
        }
    }

    private int readByte() throws IOException {
        int next = input.read();
        if (skipLineFeed) {
            skipLineFeed = false;
            if (next == '\n') {
                next = input.read();
            }
        }
        return next;
    }

    /**
     * One decoded SSE event. The name is nullable because OpenAI-compatible
     * streams normally omit it; data lines are joined with newline characters.
     *
     * @param name optional event field
     * @param data combined data fields, possibly empty
     */
    public record Event(String name, String data) {}
}
