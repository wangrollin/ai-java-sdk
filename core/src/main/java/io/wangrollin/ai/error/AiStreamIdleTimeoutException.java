package io.wangrollin.ai.error;

/**
 * Indicates that a consumed stream stopped delivering provider bytes for
 * longer than its configured idle timeout.
 */
public final class AiStreamIdleTimeoutException extends AiException {
    /**
     * Creates a stream idle timeout failure.
     *
     * @param message safe timeout summary
     */
    public AiStreamIdleTimeoutException(String message) {
        super(message);
    }

    /**
     * Creates a stream idle timeout failure that preserves the blocked-read cause.
     *
     * @param message safe timeout summary
     * @param cause underlying read or cleanup cause
     */
    public AiStreamIdleTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
