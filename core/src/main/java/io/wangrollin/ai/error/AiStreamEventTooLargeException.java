package io.wangrollin.ai.error;

/**
 * Raised when one server-sent event exceeds the client's streaming event limit.
 *
 * <p>The exception deliberately exposes only byte counts. Provider event data
 * may contain generated text or tool arguments and is never copied into the
 * message or structured error metadata.
 */
public final class AiStreamEventTooLargeException extends AiException {
    private final long maxBytes;
    private final long observedBytes;

    /**
     * Creates a streaming event size failure.
     *
     * @param maxBytes configured positive per-event limit
     * @param observedBytes bytes observed before the event was rejected
     */
    public AiStreamEventTooLargeException(long maxBytes, long observedBytes) {
        super(message(maxBytes, observedBytes));
        this.maxBytes = maxBytes;
        this.observedBytes = observedBytes;
    }

    /**
     * Returns the configured maximum event size.
     *
     * @return maximum event bytes
     */
    public long maxBytes() {
        return maxBytes;
    }

    /**
     * Returns the first byte count known to exceed the limit.
     *
     * @return observed event bytes
     */
    public long observedBytes() {
        return observedBytes;
    }

    private static String message(long maxBytes, long observedBytes) {
        if (maxBytes < 1) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        if (observedBytes <= maxBytes) {
            throw new IllegalArgumentException("observedBytes must exceed maxBytes");
        }
        return "Provider stream event exceeded the per-event limit of " + maxBytes + " bytes";
    }
}
