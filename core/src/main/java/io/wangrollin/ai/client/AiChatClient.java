package io.wangrollin.ai.client;

import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatResponse;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.error.AiException;

import java.util.Objects;

/**
 * Minimal chat contract that application code can depend on without coupling
 * itself to a concrete HTTP transport or provider implementation.
 */
public interface AiChatClient {
    /**
     * Sends a chat request and waits for the complete assistant response.
     *
     * @param request chat request to send
     * @return parsed chat response
     * @throws AiException when transport, provider, or response parsing fails
     */
    ChatResponse chat(ChatRequest request);

    /**
     * Sends a chat request with local call controls.
     *
     * <p>The default implementation preserves compatibility for third-party
     * clients that implement only the original method. Such clients must
     * override this method before accepting non-empty call controls.
     *
     * @param request chat request to send
     * @param options local execution controls
     * @return parsed chat response
     * @throws AiException when the call is cancelled, times out, or otherwise fails
     * @throws UnsupportedOperationException when a third-party implementation cannot honor controls
     */
    default ChatResponse chat(ChatRequest request, AiCallOptions options) {
        requireNoUnsupportedControls(options);
        return chat(request);
    }

    /**
     * Sends a chat request and returns an iterator over streaming deltas.
     *
     * @param request chat request to send
     * @return stream that must be closed by the caller
     * @throws AiException when the stream cannot be opened
     */
    ChatStream stream(ChatRequest request);

    /**
     * Opens a chat stream with cancellation, total-timeout, and blocked-read
     * idle controls that remain active until the stream is completed or closed.
     *
     * @param request chat request to send
     * @param options local execution controls
     * @return stream that must be closed by the caller
     * @throws AiException when the stream is cancelled, times out, or cannot be opened
     * @throws UnsupportedOperationException when a third-party implementation cannot honor controls
     */
    default ChatStream stream(ChatRequest request, AiCallOptions options) {
        requireNoUnsupportedControls(options);
        return stream(request);
    }

    private static void requireNoUnsupportedControls(AiCallOptions options) {
        AiCallOptions required = Objects.requireNonNull(options, "options must not be null");
        if (required.hasControls()) {
            throw new UnsupportedOperationException(
                    "This AiChatClient implementation does not support call controls");
        }
    }
}
