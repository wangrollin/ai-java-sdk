package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.client.RetryPolicy;

import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-executor token budget that limits retries across concurrent calls.
 *
 * <p>The budget is deliberately owned by {@link AiHttpExecutor}, rather than
 * {@link RetryPolicy}, because an immutable policy may be reused to construct
 * several clients whose runtime pressure must remain independent.
 */
final class AiRetryBudget {
    private final int capacity;
    private final AtomicInteger availableTokens;

    private AiRetryBudget(OptionalInt configuredCapacity) {
        if (configuredCapacity.isEmpty()) {
            capacity = -1;
            availableTokens = null;
            return;
        }
        capacity = configuredCapacity.getAsInt();
        availableTokens = new AtomicInteger(capacity);
    }

    static AiRetryBudget from(RetryPolicy retryPolicy) {
        Objects.requireNonNull(retryPolicy, "retryPolicy must not be null");
        return new AiRetryBudget(retryPolicy.retryBudgetCapacity());
    }

    /**
     * Reserves one token before a retry response is discarded or a retry wait
     * begins. The compare-and-set loop makes one shared budget deterministic
     * even when many logical calls fail at the same time.
     */
    boolean tryConsume() {
        if (availableTokens == null) {
            return true;
        }
        while (true) {
            int available = availableTokens.get();
            if (available == 0) {
                return false;
            }
            if (availableTokens.compareAndSet(available, available - 1)) {
                return true;
            }
        }
    }

    /**
     * Restores one token after a successful response or when retry scheduling
     * terminates before another attempt can start. Extra successes are capped
     * so the budget cannot grow beyond its configured pressure boundary.
     */
    void restore() {
        if (availableTokens == null) {
            return;
        }
        while (true) {
            int available = availableTokens.get();
            if (available == capacity) {
                return;
            }
            if (availableTokens.compareAndSet(available, available + 1)) {
                return;
            }
        }
    }
}
