package io.wangrollin.ai.client;

import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.embedding.EmbeddingResult;
import io.wangrollin.ai.error.AiException;

import java.util.Objects;

/**
 * Minimal synchronous embedding contract for retrieval and similarity workflows.
 */
public interface AiEmbeddingClient {
    /**
     * Generates one embedding per request input.
     *
     * @param request embedding request to send
     * @return vectors ordered by input index
     * @throws AiException when transport, provider, or response parsing fails
     */
    EmbeddingResult embed(EmbeddingRequest request);

    /**
     * Generates embeddings with local call controls. Stream-specific controls
     * have no effect because embedding results are not streamed.
     *
     * @param request embedding request to send
     * @param options local execution controls
     * @return vectors ordered by input index
     * @throws AiException when the call is cancelled, times out, or otherwise fails
     * @throws UnsupportedOperationException when a third-party implementation cannot honor controls
     */
    default EmbeddingResult embed(EmbeddingRequest request, AiCallOptions options) {
        AiCallOptions required = Objects.requireNonNull(options, "options must not be null");
        if (required.hasControls()) {
            throw new UnsupportedOperationException(
                    "This AiEmbeddingClient implementation does not support call controls");
        }
        return embed(request);
    }
}
