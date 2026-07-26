package io.wangrollin.ai.examples.pgvector.model;

import java.util.Objects;

/** Application-owned knowledge-base document persisted beside its embedding. */
public record KnowledgeDocument(String id, String title, String content) {
    public KnowledgeDocument {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(title, "title must not be null");
        Objects.requireNonNull(content, "content must not be null");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
    }
}
