package io.wangrollin.ai.error;

/**
 * Raised when successful model output exceeds the client's cumulative limit.
 *
 * <p>The exception carries only byte counts. It deliberately omits generated
 * text and tool arguments so operators can classify the failure without
 * leaking provider output through logs, metrics, traces, or error payloads.
 */
public final class AiOutputTooLargeException extends AiException {
    private final long maxBytes;
    private final long observedBytes;

    /**
     * Creates an output-size failure.
     *
     * @param maxBytes configured positive cumulative output limit
     * @param observedBytes generated output bytes observed before rejection
     */
    public AiOutputTooLargeException(long maxBytes, long observedBytes) {
        super(message(maxBytes, observedBytes));
        this.maxBytes = maxBytes;
        this.observedBytes = observedBytes;
    }

    /**
     * Returns the configured cumulative output limit.
     *
     * @return maximum output bytes
     */
    public long maxBytes() {
        return maxBytes;
    }

    /**
     * Returns the byte count that proved output was too large.
     *
     * @return observed output bytes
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
        return "Model output exceeded the cumulative limit of " + maxBytes + " bytes";
    }
}
