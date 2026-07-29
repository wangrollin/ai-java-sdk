package io.wangrollin.ai.examples.rag;

import io.wangrollin.ai.client.AiEmbeddingClient;
import io.wangrollin.ai.spring.autoconfigure.AiClientRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Selects the application-owned provider boundary for retrieval embeddings.
 *
 * <p>Generation continues to use the starter's default client, while embedding
 * traffic can use a different endpoint, credential, model, or provider account.
 * Exposing only {@link AiEmbeddingClient} keeps the workflow service independent
 * from registry lookup and concrete transport configuration.
 */
@Configuration(proxyBeanMethods = false)
public class RagAiClientConfiguration {
    @Bean
    AiEmbeddingClient ragEmbeddingClient(AiClientRegistry registry) {
        return registry.get("embeddings");
    }
}
