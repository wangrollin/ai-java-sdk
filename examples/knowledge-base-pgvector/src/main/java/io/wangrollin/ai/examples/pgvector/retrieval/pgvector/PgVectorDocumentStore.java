package io.wangrollin.ai.examples.pgvector.retrieval.pgvector;

import io.wangrollin.ai.examples.pgvector.model.KnowledgeDocument;
import io.wangrollin.ai.examples.pgvector.retrieval.DocumentMatch;
import io.wangrollin.ai.examples.pgvector.retrieval.DocumentVectorStore;
import io.wangrollin.ai.examples.pgvector.retrieval.EmbeddedDocument;
import io.wangrollin.ai.examples.pgvector.workflow.RagWorkflowException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

/** PostgreSQL/pgvector persistence and cosine retrieval for the example corpus. */
@Repository
public class PgVectorDocumentStore implements DocumentVectorStore {
    private static final String TABLE_NAME = "rag_documents";
    private final JdbcTemplate jdbcTemplate;

    public PgVectorDocumentStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
    }

    @Override
    public void initialize(int dimensions) {
        if (dimensions < 1 || dimensions > 2_000) {
            throw new IllegalArgumentException("dimensions must be between 1 and 2000");
        }
        try {
            jdbcTemplate.execute("CREATE EXTENSION IF NOT EXISTS vector");
            // The dimension is validated as an integer above. Keeping identifiers fixed avoids
            // turning application configuration into an SQL injection surface.
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS rag_documents (
                        id TEXT PRIMARY KEY,
                        title TEXT NOT NULL,
                        content TEXT NOT NULL,
                        embedding vector(%d) NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.formatted(dimensions));
            verifyStoredDimensions(dimensions);
            jdbcTemplate.execute("""
                    CREATE INDEX IF NOT EXISTS rag_documents_embedding_hnsw_idx
                    ON rag_documents USING hnsw (embedding vector_cosine_ops)
                    """);
        } catch (DataAccessException exception) {
            throw new RagWorkflowException("Unable to initialize the pgvector document store", exception);
        }
    }

    @Override
    public void upsertAll(List<EmbeddedDocument> documents) {
        List<EmbeddedDocument> safeDocuments = List.copyOf(
                Objects.requireNonNull(documents, "documents must not be null"));
        if (safeDocuments.isEmpty()) {
            return;
        }
        safeDocuments.forEach(document -> vectorLiteral(document.vector()));
        try {
            jdbcTemplate.batchUpdate("""
                    INSERT INTO rag_documents (id, title, content, embedding, updated_at)
                    VALUES (?, ?, ?, ?::vector, CURRENT_TIMESTAMP)
                    ON CONFLICT (id) DO UPDATE SET
                        title = EXCLUDED.title,
                        content = EXCLUDED.content,
                        embedding = EXCLUDED.embedding,
                        updated_at = CURRENT_TIMESTAMP
                    """, new BatchPreparedStatementSetter() {
                @Override
                public void setValues(PreparedStatement statement, int index) throws SQLException {
                    EmbeddedDocument embedded = safeDocuments.get(index);
                    KnowledgeDocument document = embedded.document();
                    statement.setString(1, document.id());
                    statement.setString(2, document.title());
                    statement.setString(3, document.content());
                    statement.setString(4, vectorLiteral(embedded.vector()));
                }

                @Override
                public int getBatchSize() {
                    return safeDocuments.size();
                }
            });
        } catch (DataAccessException exception) {
            throw new RagWorkflowException("Unable to persist embedded knowledge documents", exception);
        }
    }

    @Override
    public List<DocumentMatch> search(List<Double> queryVector, int topK) {
        if (topK < 1) {
            throw new IllegalArgumentException("topK must be positive");
        }
        String vector = vectorLiteral(queryVector);
        try {
            return jdbcTemplate.query(connection -> {
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT id, title, content, 1 - (embedding <=> ?::vector) AS score
                        FROM rag_documents
                        ORDER BY embedding <=> ?::vector
                        LIMIT ?
                        """);
                statement.setString(1, vector);
                statement.setString(2, vector);
                statement.setInt(3, topK);
                return statement;
            }, (resultSet, rowNumber) -> new DocumentMatch(
                    new KnowledgeDocument(
                            resultSet.getString("id"),
                            resultSet.getString("title"),
                            resultSet.getString("content")),
                    resultSet.getDouble("score")));
        } catch (DataAccessException exception) {
            throw new RagWorkflowException("Unable to search the pgvector document store", exception);
        }
    }

    private void verifyStoredDimensions(int expectedDimensions) {
        String storedType = jdbcTemplate.queryForObject("""
                SELECT format_type(attribute.atttypid, attribute.atttypmod)
                FROM pg_attribute attribute
                JOIN pg_class relation ON relation.oid = attribute.attrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                WHERE namespace.nspname = current_schema()
                  AND relation.relname = ?
                  AND attribute.attname = 'embedding'
                  AND attribute.attnum > 0
                """, String.class, TABLE_NAME);
        String expectedType = "vector(" + expectedDimensions + ")";
        if (!expectedType.equals(storedType)) {
            throw new RagWorkflowException(
                    "Existing pgvector schema uses " + storedType + " but the application requires " + expectedType);
        }
    }

    private static String vectorLiteral(List<Double> vector) {
        List<Double> safeVector = List.copyOf(Objects.requireNonNull(vector, "vector must not be null"));
        if (safeVector.isEmpty()) {
            throw new IllegalArgumentException("vector must not be empty");
        }
        StringJoiner literal = new StringJoiner(",", "[", "]");
        for (Double value : safeVector) {
            if (value == null || !Double.isFinite(value)) {
                throw new IllegalArgumentException("vector values must be finite");
            }
            literal.add(Double.toString(value));
        }
        return literal.toString();
    }
}
