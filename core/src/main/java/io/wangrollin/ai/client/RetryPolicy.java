package io.wangrollin.ai.client;

import java.time.Duration;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Retry settings for transient SDK request failures.
 */
public final class RetryPolicy {
    private static final Set<Integer> DEFAULT_RETRYABLE_STATUS_CODES = Set.of(429, 500, 502, 503, 504);
    private static final Duration DEFAULT_MAX_RETRY_AFTER = Duration.ofSeconds(60);

    private final int maxAttempts;
    private final Duration initialDelay;
    private final Duration maxDelay;
    private final Set<Integer> retryableStatusCodes;
    private final boolean respectRetryAfter;
    private final Duration maxRetryAfter;
    private final double jitterFactor;
    private final Integer retryBudgetCapacity;

    private RetryPolicy(Builder builder) {
        this.maxAttempts = builder.maxAttempts;
        this.initialDelay = builder.initialDelay;
        this.maxDelay = builder.maxDelay;
        this.retryableStatusCodes = Set.copyOf(builder.retryableStatusCodes);
        this.respectRetryAfter = builder.respectRetryAfter;
        this.maxRetryAfter = builder.maxRetryAfter;
        this.jitterFactor = builder.jitterFactor;
        this.retryBudgetCapacity = builder.retryBudgetCapacity;

        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        requireNonNegative(initialDelay, "initialDelay");
        requireNonNegative(maxDelay, "maxDelay");
        if (initialDelay.compareTo(maxDelay) > 0) {
            throw new IllegalArgumentException("initialDelay must not be greater than maxDelay");
        }
        requireNonNegative(maxRetryAfter, "maxRetryAfter");
        if (!Double.isFinite(jitterFactor) || jitterFactor < 0.0 || jitterFactor > 1.0) {
            throw new IllegalArgumentException("jitterFactor must be between 0.0 and 1.0");
        }
        if (retryBudgetCapacity != null && retryBudgetCapacity < 0) {
            throw new IllegalArgumentException("retryBudgetCapacity must not be negative");
        }
    }

    /**
     * Creates a policy that performs no retries.
     *
     * @return retry-disabled policy
     */
    public static RetryPolicy none() {
        return builder()
                .maxAttempts(1)
                .initialDelay(Duration.ZERO)
                .maxDelay(Duration.ZERO)
                .retryableStatusCodes(Set.of())
                .build();
    }

    /**
     * Creates the default retry policy for common transient provider responses.
     *
     * @return default retry policy
     */
    public static RetryPolicy defaultPolicy() {
        return builder().build();
    }

    /**
     * Starts building a retry policy.
     *
     * @return retry policy builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the total number of attempts, including the first request.
     *
     * @return total attempt count
     */
    public int maxAttempts() {
        return maxAttempts;
    }

    /**
     * Returns the delay before the first retry.
     *
     * @return initial retry delay
     */
    public Duration initialDelay() {
        return initialDelay;
    }

    /**
     * Returns the maximum exponential backoff delay.
     *
     * @return maximum retry delay
     */
    public Duration maxDelay() {
        return maxDelay;
    }

    /**
     * Returns HTTP status codes that should be retried before the attempt limit.
     *
     * @return immutable retryable status code set
     */
    public Set<Integer> retryableStatusCodes() {
        return retryableStatusCodes;
    }

    /**
     * Returns whether standard {@code Retry-After} response headers should
     * override local exponential backoff for retryable responses.
     *
     * @return whether provider retry hints are enabled
     */
    public boolean respectRetryAfter() {
        return respectRetryAfter;
    }

    /**
     * Returns the maximum accepted delay from a {@code Retry-After} header.
     *
     * @return maximum provider-directed retry delay
     */
    public Duration maxRetryAfter() {
        return maxRetryAfter;
    }

    /**
     * Returns the proportional jitter applied to local exponential backoff.
     * A value of {@code 0.0} is deterministic and {@code 1.0} enables full
     * jitter between zero and the calculated backoff.
     *
     * @return jitter factor between zero and one
     */
    public double jitterFactor() {
        return jitterFactor;
    }

    /**
     * Returns the optional shared retry-token capacity for one client.
     *
     * <p>Each scheduled retry consumes one token, while a successful HTTP
     * response restores one token up to this capacity. An empty value keeps
     * retries governed only by {@link #maxAttempts()} for compatibility.
     *
     * @return configured token capacity, or empty for an unbounded budget
     */
    public OptionalInt retryBudgetCapacity() {
        return retryBudgetCapacity == null
                ? OptionalInt.empty()
                : OptionalInt.of(retryBudgetCapacity);
    }

    /**
     * Checks whether a response status is retryable.
     *
     * @param statusCode HTTP response status
     * @return {@code true} when this status should be retried
     */
    public boolean shouldRetryStatus(int statusCode) {
        return retryableStatusCodes.contains(statusCode);
    }

    /**
     * Returns the backoff delay before the given attempt number.
     *
     * <p>Attempt {@code 1} is the original request and never waits. Attempts
     * {@code 2+} use exponential backoff capped at {@link #maxDelay()}.
     *
     * @param attemptNumber one-based attempt number
     * @return delay before that attempt
     */
    public Duration delayForAttempt(int attemptNumber) {
        if (attemptNumber <= 1 || initialDelay.isZero()) {
            return Duration.ZERO;
        }
        long multiplier = 1L << Math.min(attemptNumber - 2, 30);
        Duration delay = initialDelay.multipliedBy(multiplier);
        return delay.compareTo(maxDelay) > 0 ? maxDelay : delay;
    }

    private static void requireNonNegative(Duration value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        if (value.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
    }

    /**
     * Builder for {@link RetryPolicy}.
     */
    public static final class Builder {
        private int maxAttempts = 3;
        private Duration initialDelay = Duration.ofMillis(200);
        private Duration maxDelay = Duration.ofSeconds(2);
        private Set<Integer> retryableStatusCodes = DEFAULT_RETRYABLE_STATUS_CODES;
        private boolean respectRetryAfter = true;
        private Duration maxRetryAfter = DEFAULT_MAX_RETRY_AFTER;
        private double jitterFactor;
        private Integer retryBudgetCapacity;

        private Builder() {
        }

        /**
         * Sets the total number of attempts, including the first request.
         *
         * @param maxAttempts positive total attempt count
         * @return this builder
         */
        public Builder maxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
            return this;
        }

        /**
         * Sets the delay before the first retry.
         *
         * @param initialDelay non-negative retry delay
         * @return this builder
         */
        public Builder initialDelay(Duration initialDelay) {
            this.initialDelay = initialDelay;
            return this;
        }

        /**
         * Sets the maximum exponential backoff delay.
         *
         * @param maxDelay non-negative maximum delay
         * @return this builder
         */
        public Builder maxDelay(Duration maxDelay) {
            this.maxDelay = maxDelay;
            return this;
        }

        /**
         * Replaces the retryable HTTP status code set.
         *
         * @param retryableStatusCodes statuses that should be retried
         * @return this builder
         */
        public Builder retryableStatusCodes(Set<Integer> retryableStatusCodes) {
            if (retryableStatusCodes == null) {
                throw new IllegalArgumentException("retryableStatusCodes must not be null");
            }
            this.retryableStatusCodes = Set.copyOf(retryableStatusCodes);
            return this;
        }

        /**
         * Configures whether retryable responses can direct the next delay via
         * the standard HTTP {@code Retry-After} header.
         *
         * @param respectRetryAfter whether to honor provider retry hints
         * @return this builder
         */
        public Builder respectRetryAfter(boolean respectRetryAfter) {
            this.respectRetryAfter = respectRetryAfter;
            return this;
        }

        /**
         * Sets an independent upper bound for delays supplied through
         * {@code Retry-After}. This avoids incorrectly truncating provider
         * rate-limit guidance to the usually shorter exponential-backoff cap.
         *
         * @param maxRetryAfter non-negative provider-directed delay cap
         * @return this builder
         */
        public Builder maxRetryAfter(Duration maxRetryAfter) {
            this.maxRetryAfter = maxRetryAfter;
            return this;
        }

        /**
         * Sets proportional jitter for local exponential backoff. The actual
         * delay is selected from {@code [base * (1 - factor), base]}.
         * Provider-directed {@code Retry-After} delays are never jittered.
         *
         * @param jitterFactor value between {@code 0.0} and {@code 1.0}
         * @return this builder
         */
        public Builder jitterFactor(double jitterFactor) {
            this.jitterFactor = jitterFactor;
            return this;
        }

        /**
         * Bounds retry amplification across all calls sharing one client.
         * Each scheduled retry consumes one token and each successful HTTP
         * response restores one token. Zero suppresses every retry; omitting
         * this setting preserves the existing unlimited retry budget.
         *
         * @param retryBudgetCapacity non-negative shared token capacity
         * @return this builder
         */
        public Builder retryBudgetCapacity(int retryBudgetCapacity) {
            this.retryBudgetCapacity = retryBudgetCapacity;
            return this;
        }

        /**
         * Builds an immutable retry policy.
         *
         * @return retry policy
         */
        public RetryPolicy build() {
            return new RetryPolicy(this);
        }
    }
}
