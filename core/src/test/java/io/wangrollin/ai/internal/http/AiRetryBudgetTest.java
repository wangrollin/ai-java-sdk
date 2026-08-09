package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.client.RetryPolicy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiRetryBudgetTest {
    @Test
    void consumesRestoresAndCapsTokens() {
        AiRetryBudget budget = AiRetryBudget.from(RetryPolicy.builder()
                .retryBudgetCapacity(2)
                .build());

        assertTrue(budget.tryConsume());
        assertTrue(budget.tryConsume());
        assertFalse(budget.tryConsume());

        budget.restore();
        assertTrue(budget.tryConsume());
        assertFalse(budget.tryConsume());

        budget.restore();
        budget.restore();
        budget.restore();
        assertTrue(budget.tryConsume());
        assertTrue(budget.tryConsume());
        assertFalse(budget.tryConsume());
    }

    @Test
    void omittedCapacityRemainsUnbounded() {
        AiRetryBudget budget = AiRetryBudget.from(RetryPolicy.defaultPolicy());

        for (int retry = 0; retry < 1_000; retry++) {
            assertTrue(budget.tryConsume());
        }
    }

    @Test
    void concurrentFailuresCannotOverdrawSharedCapacity() throws Exception {
        int workers = 12;
        AiRetryBudget budget = AiRetryBudget.from(RetryPolicy.builder()
                .retryBudgetCapacity(3)
                .build());
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> reservations = new ArrayList<>();

        try {
            for (int worker = 0; worker < workers; worker++) {
                reservations.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(2, TimeUnit.SECONDS));
                    return budget.tryConsume();
                }));
            }
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();

            int accepted = 0;
            for (Future<Boolean> reservation : reservations) {
                if (reservation.get(2, TimeUnit.SECONDS)) {
                    accepted++;
                }
            }
            assertEquals(3, accepted);
            assertFalse(budget.tryConsume());
        } finally {
            executor.shutdownNow();
        }
    }
}
