package io.wangrollin.ai.examples.pgvector.retrieval;

import io.wangrollin.ai.examples.pgvector.model.KnowledgeDocument;

import java.util.Objects;

/** Persisted document returned with its cosine similarity to the query. */
public record DocumentMatch(KnowledgeDocument document, double score) {
    public DocumentMatch {
        Objects.requireNonNull(document, "document must not be null");
    }
}
