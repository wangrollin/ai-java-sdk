package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.chat.ChatDelta;
import io.wangrollin.ai.chat.ChatResponse;
import io.wangrollin.ai.chat.ChatToolCall;
import io.wangrollin.ai.error.AiOutputTooLargeException;
import io.wangrollin.ai.response.ResponseDelta;
import io.wangrollin.ai.response.ResponseResult;
import io.wangrollin.ai.response.ResponseToolCall;

import java.nio.charset.StandardCharsets;

/**
 * Counts application-visible generated output without retaining the output.
 *
 * <p>This is separate from buffered provider-body limits: raw JSON/SSE limits
 * protect transport parsing, while this limit bounds the successful text and
 * tool arguments that application code may otherwise accumulate indefinitely.
 */
public final class AiOutputLimit {
    private final long maxBytes;
    private long observedBytes;

    private AiOutputLimit(long maxBytes) {
        this.maxBytes = maxBytes;
    }

    /**
     * Creates a cumulative output limiter.
     *
     * @param maxBytes positive output byte limit
     * @return configured limiter
     */
    public static AiOutputLimit of(long maxBytes) {
        if (maxBytes < 1) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        return new AiOutputLimit(maxBytes);
    }

    /**
     * Counts one complete Chat response.
     *
     * @param response parsed response
     */
    public void count(ChatResponse response) {
        count(response.text());
        for (ChatToolCall toolCall : response.toolCalls()) {
            count(toolCall.argumentsJson());
        }
    }

    /**
     * Counts one complete Responses API result.
     *
     * @param result parsed result
     */
    public void count(ResponseResult result) {
        count(result.text());
        for (ResponseToolCall toolCall : result.toolCalls()) {
            count(toolCall.argumentsJson());
        }
    }

    /**
     * Counts one streaming Chat delta.
     *
     * @param delta parsed stream delta
     */
    public void count(ChatDelta delta) {
        count(delta.text());
        for (ChatToolCall toolCall : delta.toolCalls()) {
            count(toolCall.argumentsJson());
        }
    }

    /**
     * Counts one streaming Responses API delta.
     *
     * @param delta parsed stream delta
     */
    public void count(ResponseDelta delta) {
        count(delta.text());
        for (ResponseToolCall toolCall : delta.toolCalls()) {
            count(toolCall.argumentsJson());
        }
    }

    private void count(String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        observedBytes += value.getBytes(StandardCharsets.UTF_8).length;
        if (observedBytes > maxBytes) {
            throw new AiOutputTooLargeException(maxBytes, observedBytes);
        }
    }
}
