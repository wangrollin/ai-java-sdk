package io.wangrollin.ai.client;

import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.response.ResponseRequest;
import io.wangrollin.ai.response.ResponseResult;
import io.wangrollin.ai.response.ResponseStream;

import java.util.Objects;

/**
 * Minimal Responses API contract for text-first OpenAI-compatible integrations.
 */
public interface AiResponseClient {
    /**
     * Sends a response request and waits for the complete model output.
     *
     * @param request response request to send
     * @return parsed response result
     * @throws AiException when transport, provider, or response parsing fails
     */
    ResponseResult respond(ResponseRequest request);

    /**
     * Sends a Responses API request with local call controls.
     *
     * @param request response request to send
     * @param options local execution controls
     * @return parsed response result
     * @throws AiException when the call is cancelled, times out, or otherwise fails
     * @throws UnsupportedOperationException when a third-party implementation cannot honor controls
     */
    default ResponseResult respond(ResponseRequest request, AiCallOptions options) {
        requireNoUnsupportedControls(options);
        return respond(request);
    }

    /**
     * Sends a response request and returns an iterator over text deltas.
     *
     * @param request response request to send
     * @return stream that must be closed by the caller
     * @throws AiException when the stream cannot be opened
     */
    ResponseStream streamResponse(ResponseRequest request);

    /**
     * Opens a Responses API stream with cancellation, total-timeout, and
     * blocked-read idle controls until the stream is completed or closed.
     *
     * @param request response request to send
     * @param options local execution controls
     * @return stream that must be closed by the caller
     * @throws AiException when the stream is cancelled, times out, or cannot be opened
     * @throws UnsupportedOperationException when a third-party implementation cannot honor controls
     */
    default ResponseStream streamResponse(ResponseRequest request, AiCallOptions options) {
        requireNoUnsupportedControls(options);
        return streamResponse(request);
    }

    private static void requireNoUnsupportedControls(AiCallOptions options) {
        AiCallOptions required = Objects.requireNonNull(options, "options must not be null");
        if (required.hasControls()) {
            throw new UnsupportedOperationException(
                    "This AiResponseClient implementation does not support call controls");
        }
    }
}
