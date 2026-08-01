package io.wangrollin.ai.error;

/**
 * Indicates that an SDK operation stopped after caller-requested cancellation.
 */
public final class AiCallCancelledException extends AiException {
    /**
     * Creates a cancellation failure.
     *
     * @param message safe cancellation summary
     */
    public AiCallCancelledException(String message) {
        super(message);
    }

    /**
     * Creates a cancellation failure that preserves a cleanup or transport cause.
     *
     * @param message safe cancellation summary
     * @param cause underlying cause
     */
    public AiCallCancelledException(String message, Throwable cause) {
        super(message, cause);
    }
}
