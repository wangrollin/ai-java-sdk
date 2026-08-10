package io.wangrollin.ai.event;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AiRetryBudgetExhaustedEventTest {
    @Test
    void acceptsOnlyBoundedOperationalMetadata() {
        assertDoesNotThrow(() -> new AiRetryBudgetExhaustedEvent(
                "response.stream", true, 2, null));
        assertDoesNotThrow(() -> new AiRetryBudgetExhaustedEvent(
                "chat", false, 1, 503));

        assertThrows(NullPointerException.class, () ->
                new AiRetryBudgetExhaustedEvent(null, false, 1, null));
        assertThrows(IllegalArgumentException.class, () ->
                new AiRetryBudgetExhaustedEvent(" ", false, 1, null));
        assertThrows(IllegalArgumentException.class, () ->
                new AiRetryBudgetExhaustedEvent("chat", false, 0, null));
        assertThrows(IllegalArgumentException.class, () ->
                new AiRetryBudgetExhaustedEvent("chat", false, 1, 99));
        assertThrows(IllegalArgumentException.class, () ->
                new AiRetryBudgetExhaustedEvent("chat", false, 1, 600));
    }
}
