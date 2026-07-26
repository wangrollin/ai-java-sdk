package io.wangrollin.ai.examples.pgvector.workflow;

import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.client.AiChatClient;
import io.wangrollin.ai.client.AiEmbeddingClient;
import io.wangrollin.ai.embedding.Embedding;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.embedding.EmbeddingResult;
import io.wangrollin.ai.examples.pgvector.config.RagProperties;
import io.wangrollin.ai.examples.pgvector.model.KnowledgeDocument;
import io.wangrollin.ai.examples.pgvector.model.RagAnswer;
import io.wangrollin.ai.examples.pgvector.model.SyntheticKnowledgeBase;
import io.wangrollin.ai.examples.pgvector.retrieval.DocumentMatch;
import io.wangrollin.ai.examples.pgvector.retrieval.DocumentVectorStore;
import io.wangrollin.ai.examples.pgvector.retrieval.EmbeddedDocument;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** End-to-end durable retrieval-augmented generation workflow backed by pgvector. */
@Service
public class KnowledgeBaseRagService {
    private static final String SYSTEM_PROMPT = """
            Answer only from the supplied synthetic knowledge-base context.
            If the context is insufficient, say that the knowledge base does not contain the answer.
            """;

    private final AiEmbeddingClient embeddingClient;
    private final AiChatClient chatClient;
    private final DocumentVectorStore vectorStore;
    private final RagProperties properties;
    private final List<KnowledgeDocument> documents;

    public KnowledgeBaseRagService(
            AiEmbeddingClient embeddingClient,
            AiChatClient chatClient,
            DocumentVectorStore vectorStore,
            RagProperties properties,
            SyntheticKnowledgeBase knowledgeBase) {
        this.embeddingClient = Objects.requireNonNull(embeddingClient, "embeddingClient must not be null");
        this.chatClient = Objects.requireNonNull(chatClient, "chatClient must not be null");
        this.vectorStore = Objects.requireNonNull(vectorStore, "vectorStore must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.documents = List.copyOf(Objects.requireNonNull(knowledgeBase, "knowledgeBase must not be null").documents());
    }

    @PostConstruct
    void initializeIndex() {
        if (properties.isInitializeSchema()) {
            vectorStore.initialize(properties.getEmbeddingDimensions());
        }
        EmbeddingResult result = embeddingClient.embed(EmbeddingRequest.builder()
                .inputs(documents.stream().map(KnowledgeDocument::content).toList())
                .dimensions(properties.getEmbeddingDimensions())
                .build());
        vectorStore.upsertAll(embeddedDocuments(result));
    }

    public RagAnswer answer(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question must not be blank");
        }
        EmbeddingResult queryResult = embeddingClient.embed(EmbeddingRequest.builder()
                .input(question)
                .dimensions(properties.getEmbeddingDimensions())
                .build());
        List<Double> queryVector = singleQueryVector(queryResult);
        List<DocumentMatch> matches = vectorStore.search(queryVector, properties.getTopK());

        String answer = chatClient.chat(ChatRequest.builder()
                .message(ChatMessage.system(SYSTEM_PROMPT))
                .message(ChatMessage.user(userPrompt(question, matches)))
                .temperature(0.1)
                .build()).text();
        return new RagAnswer(answer, matches.stream().map(match -> match.document().id()).toList());
    }

    private List<EmbeddedDocument> embeddedDocuments(EmbeddingResult result) {
        if (result.embeddings().size() != documents.size()) {
            throw new RagWorkflowException("Embedding provider returned a different vector count than the document batch");
        }
        List<EmbeddedDocument> ordered = new ArrayList<>();
        for (int index = 0; index < documents.size(); index++) {
            ordered.add(null);
        }
        for (Embedding embedding : result.embeddings()) {
            int index = embedding.index();
            if (index < 0 || index >= documents.size()) {
                throw new RagWorkflowException("Embedding provider returned an out-of-range document index");
            }
            if (ordered.get(index) != null) {
                throw new RagWorkflowException("Embedding provider returned a duplicate document index");
            }
            validateDimensions(embedding.vector());
            ordered.set(index, new EmbeddedDocument(documents.get(index), embedding.vector()));
        }
        if (ordered.stream().anyMatch(Objects::isNull)) {
            throw new RagWorkflowException("Embedding provider omitted a document index");
        }
        return List.copyOf(ordered);
    }

    private List<Double> singleQueryVector(EmbeddingResult result) {
        if (result.embeddings().size() != 1 || result.embeddings().get(0).index() != 0) {
            throw new RagWorkflowException("Embedding provider returned an invalid query vector result");
        }
        List<Double> vector = result.embeddings().get(0).vector();
        validateDimensions(vector);
        return vector;
    }

    private void validateDimensions(List<Double> vector) {
        if (vector.size() != properties.getEmbeddingDimensions()) {
            throw new RagWorkflowException("Embedding provider returned a vector with unexpected dimensions");
        }
    }

    private static String userPrompt(String question, List<DocumentMatch> matches) {
        StringBuilder context = new StringBuilder();
        if (matches.isEmpty()) {
            context.append("(no matching documents)\n\n");
        } else {
            for (DocumentMatch match : matches) {
                KnowledgeDocument document = match.document();
                context.append("[source:").append(document.id()).append("] ")
                        .append(document.title()).append("\n")
                        .append(document.content()).append("\n\n");
            }
        }
        return "Context:\n" + context + "Question:\n" + question;
    }
}
