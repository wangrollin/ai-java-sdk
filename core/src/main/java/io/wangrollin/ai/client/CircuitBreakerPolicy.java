package io.wangrollin.ai.client;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

/**
 * Settings for an optional per-client circuit breaker.
 *
 * <p>The breaker counts one terminal transport outcome per logical HTTP
 * operation, after retries have finished. Configured status failures and
 * transport failures open the circuit after a consecutive threshold; any
 * other provider response resets the sequence.
 */
public final class CircuitBreakerPolicy {
    private static final Set<Integer> DEFAULT_FAILURE_STATUS_CODES = Set.of(429, 500, 502, 503, 504);
    private static final Duration DEFAULT_OPEN_DURATION = Duration.ofSeconds(30);

    private final int failureThreshold;
    private final Duration openDuration;
    private final Set<Integer> failureStatusCodes;

    private CircuitBreakerPolicy(Builder builder) {
        this.failureThreshold = builder.failureThreshold;
        this.openDuration = Objects.requireNonNull(builder.openDuration, "openDuration must not be null");
        this.failureStatusCodes = Set.copyOf(builder.failureStatusCodes);
        if (failureThreshold < 1) {
            throw new IllegalArgumentException("failureThreshold must be positive");
        }
        if (openDuration.isZero() || openDuration.isNegative()) {
            throw new IllegalArgumentException("openDuration must be positive");
        }
        try {
            openDuration.toNanos();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("openDuration is too large", e);
        }
        for (Integer statusCode : failureStatusCodes) {
            if (statusCode == null || statusCode < 100 || statusCode > 599) {
                throw new IllegalArgumentException("failureStatusCodes must contain valid HTTP statuses");
            }
        }
    }

    /** Starts building a policy with a five-failure threshold and 30-second open interval. */
    public static Builder builder() {
        return new Builder();
    }

    /** Returns the consecutive logical-operation failures required to open the circuit. */
    public int failureThreshold() {
        return failureThreshold;
    }

    /** Returns how long the circuit rejects calls before allowing one probe. */
    public Duration openDuration() {
        return openDuration;
    }

    /** Returns the HTTP statuses that count as circuit failures. */
    public Set<Integer> failureStatusCodes() {
        return failureStatusCodes;
    }

    /** Builder for {@link CircuitBreakerPolicy}. */
    public static final class Builder {
        private int failureThreshold = 5;
        private Duration openDuration = DEFAULT_OPEN_DURATION;
        private Set<Integer> failureStatusCodes = DEFAULT_FAILURE_STATUS_CODES;

        private Builder() {
        }

        /** Sets the positive consecutive failure threshold. */
        public Builder failureThreshold(int failureThreshold) {
            this.failureThreshold = failureThreshold;
            return this;
        }

        /** Sets the positive interval before a single recovery probe is allowed. */
        public Builder openDuration(Duration openDuration) {
            this.openDuration = openDuration;
            return this;
        }

        /**
         * Replaces the failure status set. An empty set is valid when only
         * terminal transport failures should affect the circuit.
         */
        public Builder failureStatusCodes(Set<Integer> failureStatusCodes) {
            this.failureStatusCodes = Set.copyOf(Objects.requireNonNull(
                    failureStatusCodes, "failureStatusCodes must not be null"));
            return this;
        }

        /** Builds the immutable policy. */
        public CircuitBreakerPolicy build() {
            return new CircuitBreakerPolicy(this);
        }
    }
}
