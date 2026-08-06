package io.wangrollin.ai.error;

/**
 * Raised when a provider response exceeds the client's buffered-body limit.
 *
 * <p>The exception exposes byte counts and the HTTP status only. It never
 * includes provider response content, so it is safe to classify in normal
 * application error handling and SDK lifecycle telemetry.
 */
public final class AiResponseTooLargeException extends AiException {
    private final long maxBytes;
    private final long observedBytes;

    /**
     * Creates a response-size failure.
     *
     * @param statusCode provider HTTP status
     * @param maxBytes configured positive response-body limit
     * @param observedBytes bytes declared or delivered before rejection
     */
    public AiResponseTooLargeException(int statusCode, long maxBytes, long observedBytes) {
        super(message(maxBytes, observedBytes), statusCode, null);
        this.maxBytes = maxBytes;
        this.observedBytes = observedBytes;
    }

    /**
     * Returns the configured maximum buffered response size.
     *
     * @return maximum response bytes
     */
    public long maxBytes() {
        return maxBytes;
    }

    /**
     * Returns the byte count that proved the response was too large.
     *
     * @return declared or observed response bytes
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
        return "Provider response exceeded the buffered body limit of " + maxBytes + " bytes";
    }
}
