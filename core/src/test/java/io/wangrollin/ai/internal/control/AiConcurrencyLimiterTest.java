package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiCancellationTokenSource;
import io.wangrollin.ai.error.AiCallCancelledException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiConcurrencyLimiterTest {
    @Test
    void cancellationWakesAQueuedCallWithoutConsumingTheSlot() throws Exception {
        AiConcurrencyLimiter limiter = AiConcurrencyLimiter.bounded(1);
        AiCallControl activeControl = AiCallControl.start(AiCallOptions.none());
        AiConcurrencyLimiter.Permit active = limiter.acquire(activeControl, "Active request");
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        AiCallControl queuedControl = AiCallControl.start(AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build());
        CountDownLatch waitingTaskStarted = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();

        try {
            Future<AiConcurrencyLimiter.Permit> queued = worker.submit(() -> {
                waitingTaskStarted.countDown();
                return limiter.acquire(queuedControl, "Queued request");
            });
            assertTrue(waitingTaskStarted.await(2, TimeUnit.SECONDS));

            cancellation.cancel();
            ExecutionException failure = org.junit.jupiter.api.Assertions.assertThrows(
                    ExecutionException.class,
                    () -> queued.get(2, TimeUnit.SECONDS));

            assertInstanceOf(AiCallCancelledException.class, failure.getCause());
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
}
