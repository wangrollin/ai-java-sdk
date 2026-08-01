package io.wangrollin.ai.error;

/**
 * Indicates that an SDK operation exhausted its call-level total timeout.
 */
public final class AiDeadlineExceededException extends AiException {
    /**
     * Creates a deadline failure.
     *
     * @param message safe timeout summary
     */
    public AiDeadlineExceededException(String message) {
        super(message);
    }

    /**
     * Creates a deadline failure that preserves a cleanup or transport cause.
     *
     * @param message safe timeout summary
     * @param cause underlying cause
     */
    public AiDeadlineExceededException(String message, Throwable cause) {
        super(message, cause);
    }
}
