package io.wangrollin.ai.examples;

import io.wangrollin.ai.chat.ChatDelta;
import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiCancellationTokenSource;
import io.wangrollin.ai.client.AiChatClient;
import io.wangrollin.ai.client.AiClient;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiDeadlineExceededException;

import java.time.Duration;

/**
 * Applies one end-to-end budget and an application-owned cancellation signal to a stream.
 */
public final class CallControlExample {
    private CallControlExample() {
    }

    public static void main(String[] args) {
        AiChatClient client = AiClient.builder()
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .baseUrl(System.getenv("OPENAI_BASE_URL"))
                .defaultModel("gpt-4.1-mini")
                // This remains the timeout for each individual HTTP attempt.
                .timeout(Duration.ofSeconds(30))
                .build();

        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        AiCallOptions options = AiCallOptions.builder()
                // A web adapter can call cancellation.cancel() when its client disconnects.
                .cancellationToken(cancellation.token())
                // The total includes opening, retries, and every lazy stream read.
                .totalTimeout(Duration.ofSeconds(45))
                .build();

        try (ChatStream stream = client.stream(ChatRequest.builder()
                .message(ChatMessage.user("Write a concise deployment checklist."))
                .build(), options)) {
            for (ChatDelta delta : stream) {
                System.out.print(delta.text());
            }
        } catch (AiCallCancelledException | AiDeadlineExceededException stopped) {
            System.err.println(stopped.getMessage());
        }
    }
}
