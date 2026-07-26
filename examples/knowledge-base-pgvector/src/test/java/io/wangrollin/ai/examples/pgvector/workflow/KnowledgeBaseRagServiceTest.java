package io.wangrollin.ai.examples.pgvector.workflow;

import io.wangrollin.ai.embedding.Embedding;
import io.wangrollin.ai.embedding.EmbeddingResult;
import io.wangrollin.ai.examples.pgvector.config.RagProperties;
import io.wangrollin.ai.examples.pgvector.model.KnowledgeDocument;
import io.wangrollin.ai.examples.pgvector.model.RagAnswer;
import io.wangrollin.ai.examples.pgvector.model.SyntheticKnowledgeBase;
import io.wangrollin.ai.examples.pgvector.retrieval.DocumentMatch;
import io.wangrollin.ai.examples.pgvector.retrieval.DocumentVectorStore;
import io.wangrollin.ai.examples.pgvector.retrieval.EmbeddedDocument;
import io.wangrollin.ai.testing.FakeAiClient;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KnowledgeBaseRagServiceTest {
    @Test
    void indexesCorpusRetrievesPersistedMatchesAndBuildsGroundedPrompt() {
        FakeAiClient client = FakeAiClient.builder()
                .embeddingResult(documentEmbeddings())
                .embeddingVector(1.0, 0.0)
                .chatResponse("Retry transient failures with bounded backoff.")
                .build();
        FakeDocumentVectorStore store = new FakeDocumentVectorStore(List.of(
                match("retries", "Retry policy", "Retry transient failures."),
                match("telemetry", "Safe telemetry", "Record safe metadata.")));
        KnowledgeBaseRagService service = serviceUsing(client, store);

        service.initializeIndex();
        RagAnswer answer = service.answer("How should retries work?");

        assertThat(store.initializedDimensions).isEqualTo(2);
        assertThat(store.persisted).extracting(document -> document.document().id())
                .containsExactly("timeouts", "retries", "telemetry");
        assertThat(store.searchedTopK).isEqualTo(2);
        assertThat(store.searchedVector).containsExactly(1.0, 0.0);
        assertThat(answer.answer()).isEqualTo("Retry transient failures with bounded backoff.");
        assertThat(answer.sourceIds()).containsExactly("retries", "telemetry");
        assertThat(client.embeddingRequests()).hasSize(2);
        assertThat(client.embeddingRequests()).allSatisfy(request -> assertThat(request.dimensions()).isEqualTo(2));
        String prompt = client.requests().get(0).messages().get(1).content();
        assertThat(prompt).contains("[source:retries]", "[source:telemetry]");
        assertThat(prompt.indexOf("[source:retries]")).isLessThan(prompt.indexOf("[source:telemetry]"));
    }

    @Test
    void tellsTheModelWhenRetrievalReturnsNoDocuments() {
        FakeAiClient client = FakeAiClient.builder()
                .embeddingResult(documentEmbeddings())
                .embeddingVector(1.0, 0.0)
                .chatResponse("The knowledge base does not contain the answer.")
                .build();
        KnowledgeBaseRagService service = serviceUsing(client, new FakeDocumentVectorStore(List.of()));

        service.initializeIndex();
        RagAnswer answer = service.answer("What is the retention policy?");

        assertThat(answer.sourceIds()).isEmpty();
        assertThat(client.requests().get(0).messages().get(1).content()).contains("(no matching documents)");
    }

    @Test
    void rejectsDocumentVectorsWithUnexpectedDimensionsBeforePersistence() {
        FakeAiClient client = FakeAiClient.builder()
                .embeddingResult(new EmbeddingResult("embedding-model", List.of(
                        new Embedding(0, List.of(0.0, 1.0, 0.0)),
                        new Embedding(1, List.of(1.0, 0.0, 0.0)),
                        new Embedding(2, List.of(0.8, 0.2, 0.0))), null))
                .build();
        FakeDocumentVectorStore store = new FakeDocumentVectorStore(List.of());

        assertThatThrownBy(() -> serviceUsing(client, store).initializeIndex())
                .isInstanceOf(RagWorkflowException.class)
                .hasMessageContaining("unexpected dimensions");
        assertThat(store.persisted).isEmpty();
    }

    @Test
    void rejectsInvalidQueryEmbeddingResultBeforeSearching() {
        FakeAiClient client = FakeAiClient.builder()
                .embeddingResult(documentEmbeddings())
                .embeddingVector(1.0, 0.0, 0.0)
                .build();
        FakeDocumentVectorStore store = new FakeDocumentVectorStore(List.of());
        KnowledgeBaseRagService service = serviceUsing(client, store);
        service.initializeIndex();

        assertThatThrownBy(() -> service.answer("question"))
                .isInstanceOf(RagWorkflowException.class)
                .hasMessageContaining("unexpected dimensions");
        assertThat(store.searchedVector).isEmpty();
    }

    private static KnowledgeBaseRagService serviceUsing(
            FakeAiClient client,
            FakeDocumentVectorStore store) {
        RagProperties properties = new RagProperties();
        properties.setTopK(2);
        properties.setEmbeddingDimensions(2);
        return new KnowledgeBaseRagService(client, client, store, properties, new SyntheticKnowledgeBase());
    }

    private static EmbeddingResult documentEmbeddings() {
        return new EmbeddingResult("embedding-model", List.of(
                new Embedding(0, List.of(0.0, 1.0)),
                new Embedding(1, List.of(1.0, 0.0)),
                new Embedding(2, List.of(0.8, 0.2))), null);
    }

    private static DocumentMatch match(String id, String title, String content) {
        return new DocumentMatch(new KnowledgeDocument(id, title, content), 0.9);
    }

    private static final class FakeDocumentVectorStore implements DocumentVectorStore {
        private final List<DocumentMatch> results;
        private int initializedDimensions;
        private List<EmbeddedDocument> persisted = List.of();
        private List<Double> searchedVector = List.of();
        private int searchedTopK;

        private FakeDocumentVectorStore(List<DocumentMatch> results) {
            this.results = List.copyOf(results);
        }

        @Override
        public void initialize(int dimensions) {
            initializedDimensions = dimensions;
        }

        @Override
        public void upsertAll(List<EmbeddedDocument> documents) {
            persisted = List.copyOf(documents);
        }

        @Override
        public List<DocumentMatch> search(List<Double> queryVector, int topK) {
            searchedVector = List.copyOf(queryVector);
            searchedTopK = topK;
            return results;
        }
    }
}
