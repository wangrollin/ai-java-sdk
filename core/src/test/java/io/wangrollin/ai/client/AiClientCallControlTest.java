package io.wangrollin.ai.client;

import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.response.ResponseRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class AiClientCallControlTest {
    @Test
    void everyClientOperationRejectsPreCancelledCallsBeforeHttp() {
        AiClient client = AiClient.builder()
                .apiKey("test-key")
                .baseUrl("http://127.0.0.1:1/v1")
                .defaultModel("test-model")
                .build();
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        cancellation.cancel();
        AiCallOptions options = AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build();
        ChatRequest chatRequest = ChatRequest.builder()
                .message(ChatMessage.user("hello"))
                .build();
        ResponseRequest responseRequest = ResponseRequest.builder().input("hello").build();
        EmbeddingRequest embeddingRequest = EmbeddingRequest.builder().input("hello").build();

        assertThrows(AiCallCancelledException.class, () -> client.chat(chatRequest, options));
        assertThrows(AiCallCancelledException.class, () -> client.stream(chatRequest, options));
        assertThrows(AiCallCancelledException.class, () -> client.respond(responseRequest, options));
        assertThrows(AiCallCancelledException.class, () -> client.streamResponse(responseRequest, options));
        assertThrows(AiCallCancelledException.class, () -> client.embed(embeddingRequest, options));
    }
}
