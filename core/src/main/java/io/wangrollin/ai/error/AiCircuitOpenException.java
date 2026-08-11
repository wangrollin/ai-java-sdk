package io.wangrollin.ai.error;

/**
 * Indicates that a client-local circuit breaker rejected a logical call.
 *
 * <p>The rejection occurs without an HTTP attempt and intentionally exposes no
 * provider endpoint, model, payload, failure count, or mutable breaker state.
 */
public final class AiCircuitOpenException extends AiException {
    /** Creates a rejection with a metadata-safe summary. */
    public AiCircuitOpenException(String message) {
        super(message);
    }
}
