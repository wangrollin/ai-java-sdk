package io.wangrollin.ai.examples.pgvector.model;

import java.util.List;

/** HTTP response containing the generated answer and persisted source identifiers. */
public record RagAnswer(String answer, List<String> sourceIds) {
    public RagAnswer {
        sourceIds = List.copyOf(sourceIds);
    }
}
