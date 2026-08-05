package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiCancellationTokenSource;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiConcurrencyRejectedException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiConcurrencyLimiterTest {
    @Test
    void boundedQueueRejectsOverflowBeforeItCanConsumeAnActiveSlot() throws Exception {
        AiConcurrencyLimiter limiter = AiConcurrencyLimiter.bounded(1, 1);
        AiCallControl activeControl = AiCallControl.start(AiCallOptions.none());
        AiConcurrencyLimiter.Permit active = limiter.acquire(activeControl, "Active request");
        AiCallControl queuedControl = AiCallControl.start(AiCallOptions.none());
        CountDownLatch queued = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try {
            Future<?> waiting = worker.submit(() -> {
                try (AiConcurrencyLimiter.Permit ignored = limiter.acquire(
                        queuedControl,
                        "Queued request",
                        queued::countDown)) {
                    // Returning the permit immediately keeps the test focused
                    // on admission rather than work performed after admission.
                }
            });
            assertTrue(queued.await(2, TimeUnit.SECONDS));

            try (AiCallControl rejectedControl = AiCallControl.start(AiCallOptions.none())) {
                AiConcurrencyRejectedException failure = assertThrows(
                        AiConcurrencyRejectedException.class,
                        () -> limiter.acquire(rejectedControl, "Overflow request"));
                assertEquals(
                        "Overflow request was rejected because the concurrency queue is full",
                        failure.getMessage());
            }

            active.close();
            waiting.get(2, TimeUnit.SECONDS);
        } finally {
            active.close();
            activeControl.close();
            queuedControl.close();
            worker.shutdownNow();
        }

        // Normal queue completion must return both the active slot and the
        // waiting capacity for later calls.
        try (AiCallControl control = AiCallControl.start(AiCallOptions.none());
                AiConcurrencyLimiter.Permit ignored = limiter.acquire(control, "Next request")) {
            // Acquisition is the assertion.
        }
    }

    @Test
    void cancellationWakesAQueuedCallWithoutConsumingTheSlot() throws Exception {
        AiConcurrencyLimiter limiter = AiConcurrencyLimiter.bounded(1, 1);
        AiCallControl activeControl = AiCallControl.start(AiCallOptions.none());
        AiConcurrencyLimiter.Permit active = limiter.acquire(activeControl, "Active request");
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        AiCallControl queuedControl = AiCallControl.start(AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build());
        CountDownLatch queuedCall = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try {
            Future<AiConcurrencyLimiter.Permit> queued = worker.submit(() -> limiter.acquire(
                    queuedControl,
                    "Queued request",
                    queuedCall::countDown));
            assertTrue(queuedCall.await(2, TimeUnit.SECONDS));

            cancellation.cancel();
            ExecutionException failure = assertThrows(
                    ExecutionException.class,
                    () -> queued.get(2, TimeUnit.SECONDS));

            assertInstanceOf(AiCallCancelledException.class, failure.getCause());

            // The active slot is still held, so reaching the replacement's
            // callback proves cancellation returned the sole queue position.
            try (AiCallControl replacementControl = AiCallControl.start(AiCallOptions.none())) {
                CountDownLatch replacementQueued = new CountDownLatch(1);
                Future<AiConcurrencyLimiter.Permit> replacement = worker.submit(() -> limiter.acquire(
                        replacementControl,
                        "Replacement request",
                        replacementQueued::countDown));
                assertTrue(replacementQueued.await(2, TimeUnit.SECONDS));
                active.close();
                replacement.get(2, TimeUnit.SECONDS).close();
            }
        } finally {
            active.close();
            activeControl.close();
            queuedControl.close();
            worker.shutdownNow();
        }

        // A cancelled waiter must not leak or manufacture a permit.
        try (AiCallControl control = AiCallControl.start(AiCallOptions.none());
                AiConcurrencyLimiter.Permit ignored = limiter.acquire(control, "Next request")) {
            // Acquisition itself proves the original slot was returned.
        }
    }

    @Test
    void validatesActiveAndQueuedLimitsTogether() {
        assertEquals(
                "maxConcurrentCalls must be positive",
                assertThrows(IllegalArgumentException.class, () ->
                        AiConcurrencyLimiter.bounded(0, 1)).getMessage());
        assertEquals(
                "maxQueuedCalls must not be negative",
                assertThrows(IllegalArgumentException.class, () ->
                        AiConcurrencyLimiter.bounded(1, -1)).getMessage());
        assertEquals(
                "maxQueuedCalls requires maxConcurrentCalls",
                assertThrows(IllegalArgumentException.class, () ->
                        AiConcurrencyLimiter.configured(null, 1)).getMessage());
    }
}
