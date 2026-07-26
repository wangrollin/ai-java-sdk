package io.wangrollin.ai.examples.pgvector.retrieval;

import io.wangrollin.ai.examples.pgvector.model.KnowledgeDocument;

import java.util.List;
import java.util.Objects;

/** Document and provider-generated vector passed across the application storage boundary. */
public record EmbeddedDocument(KnowledgeDocument document, List<Double> vector) {
    public EmbeddedDocument {
        Objects.requireNonNull(document, "document must not be null");
        vector = List.copyOf(Objects.requireNonNull(vector, "vector must not be null"));
    }
}
