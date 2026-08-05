package io.wangrollin.ai.error;

/**
 * Indicates that a bounded client concurrency queue has no remaining capacity.
 *
 * <p>The rejection happens before an HTTP attempt is created, allowing an
 * application to shed excess work without confusing local saturation with a
 * provider failure.
 */
public final class AiConcurrencyRejectedException extends AiException {
    /**
     * Creates a concurrency rejection with a metadata-safe summary.
     *
     * @param message safe rejection summary
     */
    public AiConcurrencyRejectedException(String message) {
        super(message);
    }
}
