package io.wangrollin.ai.error;

/**
 * Raised when a serialized provider request exceeds the client's body limit.
 *
 * <p>The exception deliberately exposes only byte counts. Request bodies can
 * contain prompts, image data, or tool arguments and are never copied into the
 * message or structured error metadata.
 */
public final class AiRequestTooLargeException extends AiException {
    private final long maxBytes;
    private final long observedBytes;

    /**
     * Creates a request-size failure.
     *
     * @param maxBytes configured positive request-body limit
     * @param observedBytes serialized UTF-8 bytes in the rejected body
     */
    public AiRequestTooLargeException(long maxBytes, long observedBytes) {
        super(message(maxBytes, observedBytes));
        this.maxBytes = maxBytes;
        this.observedBytes = observedBytes;
    }

    /**
     * Returns the configured maximum request size.
     *
     * @return maximum request bytes
     */
    public long maxBytes() {
        return maxBytes;
    }

    /**
     * Returns the serialized UTF-8 body size that exceeded the limit.
     *
     * @return observed request bytes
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
        return "Provider request exceeded the body limit of " + maxBytes + " bytes";
    }
}
