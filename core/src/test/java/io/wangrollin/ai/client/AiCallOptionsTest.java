package io.wangrollin.ai.client;

import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatResponse;
import io.wangrollin.ai.chat.ChatStream;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiCallOptionsTest {
    @Test
    void validatesAndBuildsCallOptions() {
        assertSame(AiCallOptions.none(), AiCallOptions.builder().build());
        assertSame(AiCancellationToken.none(), AiCallOptions.none().cancellationToken());
        assertEquals(null, AiCallOptions.none().totalTimeout());
        assertEquals(null, AiCallOptions.none().streamIdleTimeout());

        AiCancellationTokenSource source = new AiCancellationTokenSource();
        AiCallOptions options = AiCallOptions.builder()
                .totalTimeout(Duration.ofSeconds(2))
                .streamIdleTimeout(Duration.ofSeconds(1))
                .cancellationToken(source.token())
                .build();

        assertEquals(Duration.ofSeconds(2), options.totalTimeout());
        assertEquals(Duration.ofSeconds(1), options.streamIdleTimeout());
        assertSame(source.token(), options.cancellationToken());
        assertThrows(IllegalArgumentException.class, () ->
                AiCallOptions.builder().totalTimeout(Duration.ZERO).build());
        assertThrows(IllegalArgumentException.class, () ->
                AiCallOptions.builder().totalTimeout(Duration.ofSeconds(-1)).build());
        assertThrows(IllegalArgumentException.class, () ->
                AiCallOptions.builder().streamIdleTimeout(Duration.ZERO).build());
        assertThrows(IllegalArgumentException.class, () ->
                AiCallOptions.builder().streamIdleTimeout(Duration.ofSeconds(-1)).build());
        assertThrows(NullPointerException.class, () ->
                AiCallOptions.builder().streamIdleTimeout(null));
        assertThrows(NullPointerException.class, () ->
                AiCallOptions.builder().cancellationToken(null));
    }

    @Test
    void cancellationIsIdempotentAndNotifiesEachActiveRegistrationOnce() throws Exception {
        AiCancellationTokenSource source = new AiCancellationTokenSource();
        AtomicInteger notifications = new AtomicInteger();
        AiCancellationToken.Registration active = source.token().onCancellation(notifications::incrementAndGet);
        AiCancellationToken.Registration removed = source.token().onCancellation(notifications::incrementAndGet);
        removed.close();
        ExecutorService workers = Executors.newFixedThreadPool(4);

        try {
            List<Future<Boolean>> cancellations = new ArrayList<>();
            for (int index = 0; index < 16; index++) {
                cancellations.add(workers.submit(source::cancel));
            }
            int firstCallCount = 0;
            for (Future<Boolean> cancellation : cancellations) {
                if (cancellation.get()) {
                    firstCallCount++;
                }
            }

            assertEquals(1, firstCallCount);
            assertEquals(1, notifications.get());
            assertTrue(source.isCancellationRequested());
            assertTrue(source.token().isCancellationRequested());

            source.token().onCancellation(notifications::incrementAndGet).close();
            assertEquals(2, notifications.get());
            active.close();
            assertFalse(source.cancel());
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void legacyThirdPartyClientRejectsControlsItCannotHonor() {
        AiChatClient legacyClient = new AiChatClient() {
            @Override
            public ChatResponse chat(ChatRequest request) {
                return new ChatResponse("ok");
            }

            @Override
            public ChatStream stream(ChatRequest request) {
                throw new UnsupportedOperationException();
            }
        };
        ChatRequest request = ChatRequest.builder().message(ChatMessage.user("hello")).build();

        assertEquals("ok", legacyClient.chat(request, AiCallOptions.none()).text());
        UnsupportedOperationException failure = assertThrows(UnsupportedOperationException.class, () ->
                legacyClient.chat(request, AiCallOptions.builder()
                        .totalTimeout(Duration.ofSeconds(1))
                        .build()));

        assertTrue(failure.getMessage().contains("does not support call controls"));
    }
}
