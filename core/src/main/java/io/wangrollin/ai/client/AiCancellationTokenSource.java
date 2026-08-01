package io.wangrollin.ai.client;

/**
 * Mutable owner of an {@link AiCancellationToken}.
 *
 * <p>Keep the source in the component that owns the work and pass only
 * {@link #token()} to code that should observe cancellation.
 */
public final class AiCancellationTokenSource {
    private final AiCancellationToken.State state = new AiCancellationToken.State(false);
    private final AiCancellationToken token = new AiCancellationToken(state);

    /**
     * Creates an active cancellation source.
     */
    public AiCancellationTokenSource() {
    }

    /**
     * Returns the read-only token associated with this source.
     *
     * @return stable cancellation token
     */
    public AiCancellationToken token() {
        return token;
    }

    /**
     * Requests cancellation once.
     *
     * @return {@code true} for the first cancellation request, otherwise {@code false}
     */
    public boolean cancel() {
        return state.cancel();
    }

    /**
     * Returns whether cancellation has already been requested.
     *
     * @return current cancellation state
     */
    public boolean isCancellationRequested() {
        return token.isCancellationRequested();
    }
}
