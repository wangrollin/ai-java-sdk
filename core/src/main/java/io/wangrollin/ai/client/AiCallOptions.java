package io.wangrollin.ai.client;

import java.time.Duration;
import java.util.Objects;

/**
 * Local execution controls for one AI operation.
 *
 * <p>These options affect SDK transport behavior only. They are never encoded
 * into provider request payloads, and they do not replace the client's
 * per-attempt HTTP timeout.
 */
public final class AiCallOptions {
    private static final AiCallOptions NONE = new AiCallOptions(null, AiCancellationToken.none());

    private final Duration totalTimeout;
    private final AiCancellationToken cancellationToken;

    private AiCallOptions(Duration totalTimeout, AiCancellationToken cancellationToken) {
        if (totalTimeout != null && (totalTimeout.isZero() || totalTimeout.isNegative())) {
            throw new IllegalArgumentException("totalTimeout must be positive");
        }
        this.totalTimeout = totalTimeout;
        this.cancellationToken = Objects.requireNonNull(
                cancellationToken,
                "cancellationToken must not be null");
    }

    /**
     * Returns call options without cancellation or an end-to-end timeout.
     *
     * @return reusable default options
     */
    public static AiCallOptions none() {
        return NONE;
    }

    /**
     * Starts building call options.
     *
     * @return call options builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the end-to-end timeout, or {@code null} when no total budget is set.
     *
     * @return optional total timeout
     */
    public Duration totalTimeout() {
        return totalTimeout;
    }

    /**
     * Returns the token observed by this call.
     *
     * @return cancellation token, never {@code null}
     */
    public AiCancellationToken cancellationToken() {
        return cancellationToken;
    }

    boolean hasControls() {
        return totalTimeout != null || !cancellationToken.isNone();
    }

    /**
     * Builder for {@link AiCallOptions}.
     */
    public static final class Builder {
        private Duration totalTimeout;
        private AiCancellationToken cancellationToken = AiCancellationToken.none();

        private Builder() {
        }

        /**
         * Sets a positive budget for the complete operation, including retries
         * and streaming consumption.
         *
         * @param totalTimeout end-to-end timeout
         * @return this builder
         */
        public Builder totalTimeout(Duration totalTimeout) {
            this.totalTimeout = Objects.requireNonNull(totalTimeout, "totalTimeout must not be null");
            return this;
        }

        /**
         * Sets the cooperative cancellation token for this call.
         *
         * @param cancellationToken token owned by the calling application
         * @return this builder
         */
        public Builder cancellationToken(AiCancellationToken cancellationToken) {
            this.cancellationToken = Objects.requireNonNull(
                    cancellationToken,
                    "cancellationToken must not be null");
            return this;
        }

        /**
         * Builds validated call options.
         *
         * @return immutable call options
         */
        public AiCallOptions build() {
            if (totalTimeout == null && cancellationToken.isNone()) {
                return NONE;
            }
            return new AiCallOptions(totalTimeout, cancellationToken);
        }
    }
}
