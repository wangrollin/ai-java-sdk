package io.wangrollin.ai.client;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetryPolicyTest {
    @Test
    void validatesRetryPolicy() {
        IllegalArgumentException maxAttempts = assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder()
                .maxAttempts(0)
                .build());
        IllegalArgumentException initialDelay = assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder()
                .initialDelay(Duration.ofMillis(-1))
                .build());
        IllegalArgumentException maxDelay = assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder()
                .maxDelay(Duration.ofMillis(-1))
                .build());
        IllegalArgumentException delayOrder = assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder()
                .initialDelay(Duration.ofSeconds(2))
                .maxDelay(Duration.ofSeconds(1))
                .build());
        IllegalArgumentException maxRetryAfter = assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder()
                .maxRetryAfter(Duration.ofMillis(-1))
                .build());
        IllegalArgumentException jitterFactor = assertThrows(IllegalArgumentException.class, () -> RetryPolicy.builder()
                .jitterFactor(1.1)
                .build());
        IllegalArgumentException retryBudgetCapacity = assertThrows(IllegalArgumentException.class, () ->
                RetryPolicy.builder()
                        .retryBudgetCapacity(-1)
                        .build());

        assertEquals("maxAttempts must be positive", maxAttempts.getMessage());
        assertEquals("initialDelay must not be negative", initialDelay.getMessage());
        assertEquals("maxDelay must not be negative", maxDelay.getMessage());
        assertEquals("initialDelay must not be greater than maxDelay", delayOrder.getMessage());
        assertEquals("maxRetryAfter must not be negative", maxRetryAfter.getMessage());
        assertEquals("jitterFactor must be between 0.0 and 1.0", jitterFactor.getMessage());
        assertEquals("retryBudgetCapacity must not be negative", retryBudgetCapacity.getMessage());
    }

    @Test
    void computesExponentialBackoffWithMaximumDelay() {
        RetryPolicy policy = RetryPolicy.builder()
                .maxAttempts(5)
                .initialDelay(Duration.ofMillis(100))
                .maxDelay(Duration.ofMillis(250))
                .build();

        assertEquals(Duration.ZERO, policy.delayForAttempt(1));
        assertEquals(Duration.ofMillis(100), policy.delayForAttempt(2));
        assertEquals(Duration.ofMillis(200), policy.delayForAttempt(3));
        assertEquals(Duration.ofMillis(250), policy.delayForAttempt(4));
    }

    @Test
    void exposesCompatibleSmartRetryDefaultsAndOverrides() {
        RetryPolicy defaults = RetryPolicy.defaultPolicy();

        assertTrue(defaults.respectRetryAfter());
        assertEquals(Duration.ofSeconds(60), defaults.maxRetryAfter());
        assertEquals(0.0, defaults.jitterFactor());
        assertTrue(defaults.retryBudgetCapacity().isEmpty());

        RetryPolicy custom = RetryPolicy.builder()
                .respectRetryAfter(false)
                .maxRetryAfter(Duration.ofSeconds(12))
                .jitterFactor(0.5)
                .retryBudgetCapacity(8)
                .build();

        assertFalse(custom.respectRetryAfter());
        assertEquals(Duration.ofSeconds(12), custom.maxRetryAfter());
        assertEquals(0.5, custom.jitterFactor());
        assertEquals(8, custom.retryBudgetCapacity().orElseThrow());
    }
}
