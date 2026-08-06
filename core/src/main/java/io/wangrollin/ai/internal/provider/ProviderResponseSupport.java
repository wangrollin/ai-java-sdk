package io.wangrollin.ai.internal.provider;

import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.embedding.EmbeddingResult;
import io.wangrollin.ai.error.AiError;
import io.wangrollin.ai.error.AiException;

/** Shared provider-response checks used after bounded transport buffering. */
public final class ProviderResponseSupport {
    private ProviderResponseSupport() {}

    /** Validates provider vector count, ordering, and requested dimensions. */
    public static void validateEmbeddings(EmbeddingRequest request, EmbeddingResult result) {
        if (result.embeddings().size() != request.inputs().size()) {
            throw new AiException("Embedding response count does not match request input count");
        }
        for (int index = 0; index < result.embeddings().size(); index++) {
            var embedding = result.embeddings().get(index);
            if (embedding.index() != index) {
                throw new AiException("Embedding response indices must cover every request input");
            }
            if (request.dimensions() != null && embedding.vector().size() != request.dimensions()) {
                throw new AiException("Embedding response vector dimensions do not match the request");
            }
        }
    }

    /** Builds the existing structured SDK failure from a bounded provider error body. */
    public static AiException providerError(
            AiProviderAdapter adapter,
            String requestDescription,
            int statusCode,
            String body) {
        AiError error = adapter.parseError(body);
        String detail = error != null && error.message() != null ? error.message() : summarize(body);
        return new AiException(
                requestDescription + " failed with HTTP status " + statusCode + ": " + detail,
                statusCode,
                error);
    }

    private static String summarize(String body) {
        if (body == null || body.isBlank()) {
            return "<empty body>";
        }
        String normalized = body.replaceAll("\\s+", " ").trim();
        return normalized.length() <= 500 ? normalized : normalized.substring(0, 500) + "...";
    }
}
