package io.wangrollin.ai.examples.pgvector.retrieval;

import java.util.List;

/**
 * Narrow application-level storage seam for this example.
 *
 * <p>It deliberately remains outside the reusable SDK modules because schema,
 * metadata, tenancy, ingestion, and deletion semantics vary by application.
 */
public interface DocumentVectorStore {
    void initialize(int dimensions);

    void upsertAll(List<EmbeddedDocument> documents);

    List<DocumentMatch> search(List<Double> queryVector, int topK);
}
