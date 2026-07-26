package io.wangrollin.ai.examples.pgvector;

import io.wangrollin.ai.examples.pgvector.config.RagProperties;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/** Spring Boot marker for the durable pgvector RAG workflow example. */
@SpringBootApplication
@EnableConfigurationProperties(RagProperties.class)
public class KnowledgeBasePgVectorApplication {
}
