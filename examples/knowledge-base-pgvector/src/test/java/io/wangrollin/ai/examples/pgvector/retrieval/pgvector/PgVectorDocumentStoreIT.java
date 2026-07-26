package io.wangrollin.ai.examples.pgvector.retrieval.pgvector;

import io.wangrollin.ai.examples.pgvector.model.KnowledgeDocument;
import io.wangrollin.ai.examples.pgvector.retrieval.DocumentMatch;
import io.wangrollin.ai.examples.pgvector.retrieval.EmbeddedDocument;
import io.wangrollin.ai.examples.pgvector.workflow.RagWorkflowException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PgVectorDocumentStoreIT {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("pgvector/pgvector:pg16");

    @Test
    void initializesSchemaUpsertsDocumentsAndSearchesByCosineSimilarity() {
        JdbcTemplate jdbcTemplate = jdbcTemplate();
        PgVectorDocumentStore store = new PgVectorDocumentStore(jdbcTemplate);
        store.initialize(2);
        store.upsertAll(List.of(
                embedded("north", "North", "Points north", 0.0, 1.0),
                embedded("east", "East", "Points east", 1.0, 0.0),
                embedded("near-east", "Near east", "Mostly east", 0.8, 0.2)));

        List<DocumentMatch> matches = store.search(List.of(1.0, 0.0), 2);

        assertThat(matches).extracting(match -> match.document().id())
                .containsExactly("east", "near-east");
        assertThat(matches.get(0).score()).isCloseTo(1.0, within(0.000_001));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_indexes WHERE indexname = 'rag_documents_embedding_hnsw_idx'",
                Integer.class)).isEqualTo(1);

        store.upsertAll(List.of(embedded("east", "Updated east", "Updated content", 0.9, 0.1)));
        assertThat(store.search(List.of(1.0, 0.0), 1).get(0).document().title()).isEqualTo("Updated east");
    }

    @Test
    void rejectsAnExistingTableWithDifferentDimensions() {
        PgVectorDocumentStore store = new PgVectorDocumentStore(jdbcTemplate());
        store.initialize(2);

        assertThatThrownBy(() -> store.initialize(3))
                .isInstanceOf(RagWorkflowException.class)
                .hasMessageContaining("vector(2)")
                .hasMessageContaining("vector(3)");
    }

    private static JdbcTemplate jdbcTemplate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName(POSTGRES.getDriverClassName());
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUsername(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        return new JdbcTemplate(dataSource);
    }

    private static EmbeddedDocument embedded(
            String id,
            String title,
            String content,
            double first,
            double second) {
        return new EmbeddedDocument(new KnowledgeDocument(id, title, content), List.of(first, second));
    }

    private static org.assertj.core.data.Offset<Double> within(double value) {
        return org.assertj.core.data.Offset.offset(value);
    }
}
