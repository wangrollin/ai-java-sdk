package io.wangrollin.ai.spring.autoconfigure;

import io.wangrollin.ai.client.AiChatClient;
import io.wangrollin.ai.client.AiClient;
import io.wangrollin.ai.client.AiEmbeddingClient;
import io.wangrollin.ai.client.AiResponseClient;
import io.wangrollin.ai.client.CircuitBreakerPolicy;
import io.wangrollin.ai.client.RetryPolicy;
import io.wangrollin.ai.diagnostic.AiPayloadDiagnosticsListener;
import io.wangrollin.ai.diagnostic.AiRedactionPolicy;
import io.wangrollin.ai.event.AiEventListener;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Spring Boot auto-configuration for the default OpenAI-compatible SDK client.
 *
 * <p>The starter creates exactly one default {@link AiClient} when the
 * application has not supplied its own SDK client. The concrete bean implements
 * {@link AiChatClient}, {@link AiResponseClient}, and {@link AiEmbeddingClient},
 * so application code can depend on the narrower interface it needs.
 */
@AutoConfiguration
@ConditionalOnClass(AiClient.class)
@EnableConfigurationProperties(AiSdkProperties.class)
public class AiSdkAutoConfiguration {
    private static final Pattern CLIENT_NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    @Bean
    @ConditionalOnMissingBean({
            AiClient.class, AiChatClient.class, AiResponseClient.class, AiEmbeddingClient.class
    })
    AiClient aiClient(
            AiSdkProperties properties,
            ObjectProvider<AiEventListener> eventListener,
            ObjectProvider<AiPayloadDiagnosticsListener> payloadDiagnosticsListener,
            ObjectProvider<AiRedactionPolicy> redactionPolicy,
            ObjectProvider<HttpClient> httpClient) {
        AiClient.Builder builder = AiClient.builder()
                .apiKey(properties.requireApiKey())
                .baseUrl(properties.requireBaseUrl())
                .defaultModel(properties.requireModel())
                .defaultEmbeddingModel(properties.embeddingModelOrDefault())
                .providerPreset(properties.requireProviderPreset())
                .provider(properties.requireProvider())
                .timeout(properties.requireTimeout())
                .maxRequestBytes(properties.getMaxRequestBytes())
                .maxBufferedResponseBytes(properties.getMaxBufferedResponseBytes())
                .maxStreamEventBytes(properties.getMaxStreamEventBytes())
                .maxOutputBytes(properties.getMaxOutputBytes())
                .retryPolicy(retryPolicy(properties.getRetry()));

        eventListener.ifAvailable(builder::eventListener);
        payloadDiagnosticsListener.ifAvailable(builder::payloadDiagnosticsListener);
        redactionPolicy.ifAvailable(builder::redactionPolicy);
        httpClient.ifAvailable(builder::httpClient);
        applyConcurrencyLimits(
                builder,
                properties.getMaxConcurrentCalls(),
                properties.getMaxQueuedCalls());
        applyCircuitBreaker(builder, properties.getCircuitBreaker());

        return builder.build();
    }

    /**
     * Creates an immutable registry containing the existing default client and
     * any additional clients declared under {@code ai.sdk.clients}.
     *
     * <p>A single custom {@link AiClient} can become the registry default while
     * named clients remain starter-managed. Applications that need different
     * construction rules can provide their own {@link AiClientRegistry} bean.
     */
    @Bean
    @ConditionalOnMissingBean(AiClientRegistry.class)
    @ConditionalOnSingleCandidate(AiClient.class)
    AiClientRegistry aiClientRegistry(
            AiClient defaultClient,
            AiSdkProperties properties,
            ObjectProvider<AiEventListener> eventListener,
            ObjectProvider<AiPayloadDiagnosticsListener> payloadDiagnosticsListener,
            ObjectProvider<AiRedactionPolicy> redactionPolicy,
            ObjectProvider<HttpClient> httpClient) {
        Map<String, AiClient> clients = new LinkedHashMap<>();
        clients.put(AiClientRegistry.DEFAULT_CLIENT_NAME, defaultClient);
        properties.getClients().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> clients.put(
                        requireClientName(entry.getKey()),
                        namedClient(
                                entry.getKey(),
                                entry.getValue(),
                                eventListener,
                                payloadDiagnosticsListener,
                                redactionPolicy,
                                httpClient)));
        return new AiClientRegistry(clients);
    }

    private static AiClient namedClient(
            String name,
            AiSdkProperties.Client properties,
            ObjectProvider<AiEventListener> eventListener,
            ObjectProvider<AiPayloadDiagnosticsListener> payloadDiagnosticsListener,
            ObjectProvider<AiRedactionPolicy> redactionPolicy,
            ObjectProvider<HttpClient> httpClient) {
        if (properties == null) {
            throw new IllegalStateException("ai.sdk.clients." + name + " must not be null");
        }
        String prefix = "ai.sdk.clients." + name;
        AiClient.Builder builder = AiClient.builder()
                .apiKey(properties.requireApiKey(prefix))
                .baseUrl(properties.requireBaseUrl(prefix))
                .defaultModel(properties.requireModel(prefix))
                .defaultEmbeddingModel(properties.embeddingModelOrDefault(prefix))
                .providerPreset(properties.requireProviderPreset(prefix))
                .provider(properties.requireProvider(prefix))
                .timeout(properties.requireTimeout(prefix))
                .maxRequestBytes(properties.getMaxRequestBytes())
                .maxBufferedResponseBytes(properties.getMaxBufferedResponseBytes())
                .maxStreamEventBytes(properties.getMaxStreamEventBytes())
                .maxOutputBytes(properties.getMaxOutputBytes())
                .retryPolicy(retryPolicy(properties.getRetry()));

        eventListener.ifAvailable(builder::eventListener);
        payloadDiagnosticsListener.ifAvailable(builder::payloadDiagnosticsListener);
        redactionPolicy.ifAvailable(builder::redactionPolicy);
        httpClient.ifAvailable(builder::httpClient);
        applyConcurrencyLimits(
                builder,
                properties.getMaxConcurrentCalls(),
                properties.getMaxQueuedCalls());
        applyCircuitBreaker(builder, properties.getCircuitBreaker());
        return builder.build();
    }

    private static void applyConcurrencyLimits(
            AiClient.Builder builder,
            Integer maxConcurrentCalls,
            Integer maxQueuedCalls) {
        if (maxConcurrentCalls != null) {
            builder.maxConcurrentCalls(maxConcurrentCalls);
        }
        if (maxQueuedCalls != null) {
            builder.maxQueuedCalls(maxQueuedCalls);
        }
    }

    private static void applyCircuitBreaker(
            AiClient.Builder builder,
            AiSdkProperties.CircuitBreaker circuitBreaker) {
        if (circuitBreaker == null || !circuitBreaker.isEnabled()) {
            return;
        }
        CircuitBreakerPolicy.Builder policy = CircuitBreakerPolicy.builder()
                .failureThreshold(circuitBreaker.getFailureThreshold())
                .openDuration(circuitBreaker.getOpenDuration());
        Set<Integer> failureStatusCodes = circuitBreaker.getFailureStatusCodes();
        if (failureStatusCodes != null) {
            policy.failureStatusCodes(failureStatusCodes);
        }
        builder.circuitBreakerPolicy(policy.build());
    }

    private static String requireClientName(String name) {
        if (name == null || !CLIENT_NAME.matcher(name).matches()) {
            throw new IllegalStateException(
                    "ai.sdk.clients names must use lowercase kebab-case: " + name);
        }
        if (AiClientRegistry.DEFAULT_CLIENT_NAME.equals(name)) {
            throw new IllegalStateException("ai.sdk.clients.default is reserved for the default client");
        }
        return name;
    }

    private static RetryPolicy retryPolicy(AiSdkProperties.Retry retry) {
        if (retry == null || !retry.isEnabled()) {
            return RetryPolicy.none();
        }

        RetryPolicy.Builder builder = RetryPolicy.builder()
                .maxAttempts(retry.getMaxAttempts())
                .initialDelay(retry.getInitialDelay())
                .maxDelay(retry.getMaxDelay())
                .respectRetryAfter(retry.isRespectRetryAfter())
                .maxRetryAfter(retry.getMaxRetryAfter())
                .jitterFactor(retry.getJitterFactor());
        Set<Integer> statusCodes = retry.getStatusCodes();
        if (statusCodes != null) {
            builder.retryableStatusCodes(statusCodes);
        }
        Integer retryBudgetCapacity = retry.getBudgetCapacity();
        if (retryBudgetCapacity != null) {
            builder.retryBudgetCapacity(retryBudgetCapacity);
        }
        return builder.build();
    }
}
