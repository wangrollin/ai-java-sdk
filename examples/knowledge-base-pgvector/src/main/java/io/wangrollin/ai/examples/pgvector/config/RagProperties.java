package io.wangrollin.ai.examples.pgvector.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Application-owned indexing and retrieval settings for the pgvector example. */
@ConfigurationProperties("app.rag")
public class RagProperties {
    private static final int MAX_PGVECTOR_DIMENSIONS = 2_000;

    private int topK = 2;
    private int embeddingDimensions = 256;
    private boolean initializeSchema = true;

    public int getTopK() {
        return topK;
    }

    public void setTopK(int topK) {
        if (topK < 1) {
            throw new IllegalArgumentException("app.rag.top-k must be positive");
        }
        this.topK = topK;
    }

    public int getEmbeddingDimensions() {
        return embeddingDimensions;
    }

    public void setEmbeddingDimensions(int embeddingDimensions) {
        if (embeddingDimensions < 1 || embeddingDimensions > MAX_PGVECTOR_DIMENSIONS) {
            throw new IllegalArgumentException("app.rag.embedding-dimensions must be between 1 and 2000");
        }
        this.embeddingDimensions = embeddingDimensions;
    }

    public boolean isInitializeSchema() {
        return initializeSchema;
    }

    public void setInitializeSchema(boolean initializeSchema) {
        this.initializeSchema = initializeSchema;
    }
}
