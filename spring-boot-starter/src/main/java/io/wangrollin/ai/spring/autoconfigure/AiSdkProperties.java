package io.wangrollin.ai.spring.autoconfigure;

import io.wangrollin.ai.client.AiClient;
import io.wangrollin.ai.client.AiProvider;
import io.wangrollin.ai.client.AiProviderPreset;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Configuration properties for the default {@link AiClient} managed by Spring Boot.
 *
 * <p>The starter keeps provider credentials in external application configuration
 * instead of embedding them in code. The API key, base URL, and model are intentionally
 * validated when the client bean is created so applications fail fast during
 * startup if required runtime configuration is missing.
 */
@ConfigurationProperties("ai.sdk")
public class AiSdkProperties {
    /**
     * Provider API key passed through the selected protocol's authentication headers.
     */
    private String apiKey;

    /**
     * Default model used when an SDK request does not set a request-level model.
     */
    private String model;

    /**
     * Default embedding model. When omitted, embedding requests use {@link #model}
     * so existing starter configurations remain compatible.
     */
    private String embeddingModel;

    /**
     * Provider base URL supplied by application configuration.
     */
    private String baseUrl;

    /**
     * Provider protocol used to translate SDK requests into provider HTTP payloads.
     */
    private AiProvider provider = AiProvider.OPENAI_COMPATIBLE;

    /**
     * Provider preset used to select protocol defaults and expose endpoint references.
     */
    private AiProviderPreset providerPreset = AiProviderPreset.OPENAI;

    /**
     * HTTP connection and request timeout.
     */
    private Duration timeout = AiClient.DEFAULT_TIMEOUT;

    /**
     * Maximum serialized UTF-8 bytes accepted for one provider request.
     */
    private int maxRequestBytes = AiClient.DEFAULT_MAX_REQUEST_BYTES;

    /**
     * Maximum bytes buffered for one JSON success or provider error response.
     */
    private int maxBufferedResponseBytes = AiClient.DEFAULT_MAX_BUFFERED_RESPONSE_BYTES;

    /**
     * Maximum field bytes accepted in one server-sent event.
     */
    private int maxStreamEventBytes = AiClient.DEFAULT_MAX_STREAM_EVENT_BYTES;

    /**
     * Maximum cumulative generated text and tool-argument bytes for one call.
     */
    private int maxOutputBytes = AiClient.DEFAULT_MAX_OUTPUT_BYTES;

    /**
     * Optional maximum number of logical calls active on the default client.
     * A missing value preserves unbounded concurrency.
     */
    private Integer maxConcurrentCalls;

    /**
     * Optional maximum number of calls waiting on the default client.
     * Requires {@link #maxConcurrentCalls}; zero rejects excess calls immediately.
     */
    private Integer maxQueuedCalls;

    /**
     * Retry settings for transient provider failures.
     */
    private Retry retry = new Retry();

    /**
     * Optional circuit breaker for sustained provider outages.
     */
    private CircuitBreaker circuitBreaker = new CircuitBreaker();

    /**
     * Additional named clients with fully independent provider configuration.
     *
     * <p>Named clients deliberately do not inherit credentials, endpoints, models,
     * timeouts, or retry settings from the default client. This prevents a partial
     * override from silently routing traffic through the wrong provider account.
     */
    private Map<String, Client> clients = new LinkedHashMap<>();

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public AiProvider getProvider() {
        return provider;
    }

    public void setProvider(AiProvider provider) {
        this.provider = provider == null ? AiProvider.OPENAI_COMPATIBLE : provider;
    }

    public AiProviderPreset getProviderPreset() {
        return providerPreset;
    }

    public void setProviderPreset(AiProviderPreset providerPreset) {
        this.providerPreset = providerPreset == null ? AiProviderPreset.OPENAI : providerPreset;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public int getMaxRequestBytes() {
        return maxRequestBytes;
    }

    public void setMaxRequestBytes(int maxRequestBytes) {
        this.maxRequestBytes = maxRequestBytes;
    }

    public int getMaxBufferedResponseBytes() {
        return maxBufferedResponseBytes;
    }

    public void setMaxBufferedResponseBytes(int maxBufferedResponseBytes) {
        this.maxBufferedResponseBytes = maxBufferedResponseBytes;
    }

    public int getMaxStreamEventBytes() {
        return maxStreamEventBytes;
    }

    public void setMaxStreamEventBytes(int maxStreamEventBytes) {
        this.maxStreamEventBytes = maxStreamEventBytes;
    }

    public int getMaxOutputBytes() {
        return maxOutputBytes;
    }

    public void setMaxOutputBytes(int maxOutputBytes) {
        this.maxOutputBytes = maxOutputBytes;
    }

    public Integer getMaxConcurrentCalls() {
        return maxConcurrentCalls;
    }

    public void setMaxConcurrentCalls(Integer maxConcurrentCalls) {
        this.maxConcurrentCalls = maxConcurrentCalls;
    }

    public Integer getMaxQueuedCalls() {
        return maxQueuedCalls;
    }

    public void setMaxQueuedCalls(Integer maxQueuedCalls) {
        this.maxQueuedCalls = maxQueuedCalls;
    }

    public Retry getRetry() {
        return retry;
    }

    public void setRetry(Retry retry) {
        this.retry = retry == null ? new Retry() : retry;
    }

    public CircuitBreaker getCircuitBreaker() {
        return circuitBreaker;
    }

    public void setCircuitBreaker(CircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker == null ? new CircuitBreaker() : circuitBreaker;
    }

    public Map<String, Client> getClients() {
        return clients;
    }

    public void setClients(Map<String, Client> clients) {
        this.clients = clients == null ? new LinkedHashMap<>() : new LinkedHashMap<>(clients);
    }

    String requireApiKey() {
        return requireText(apiKey, "ai.sdk.api-key");
    }

    String requireModel() {
        return requireText(model, "ai.sdk.model");
    }

    String embeddingModelOrDefault() {
        if (embeddingModel == null) {
            return requireModel();
        }
        return requireText(embeddingModel, "ai.sdk.embedding-model");
    }

    String requireBaseUrl() {
        return requireText(baseUrl, "ai.sdk.base-url");
    }

    Duration requireTimeout() {
        if (timeout == null) {
            throw new IllegalStateException("ai.sdk.timeout must not be null");
        }
        return timeout;
    }

    AiProvider requireProvider() {
        if (provider == null) {
            throw new IllegalStateException("ai.sdk.provider must not be null");
        }
        return provider;
    }

    AiProviderPreset requireProviderPreset() {
        if (providerPreset == null) {
            throw new IllegalStateException("ai.sdk.provider-preset must not be null");
        }
        return providerPreset;
    }

    private static String requireText(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " must be configured");
        }
        return value;
    }

    /**
     * Fully independent configuration for one entry under {@code ai.sdk.clients}.
     */
    public static class Client {
        /** Provider API key used only by this named client. */
        private String apiKey;

        /** Default generation model used only by this named client. */
        private String model;

        /** Optional Embedding default, falling back to this client's generation model. */
        private String embeddingModel;

        /** Provider base URL used only by this named client. */
        private String baseUrl;

        /** Provider wire protocol selected for this named client. */
        private AiProvider provider = AiProvider.OPENAI_COMPATIBLE;

        /** Provider preset metadata selected for this named client. */
        private AiProviderPreset providerPreset = AiProviderPreset.OPENAI;

        /** HTTP connection and request timeout used only by this named client. */
        private Duration timeout = AiClient.DEFAULT_TIMEOUT;

        /** Maximum serialized request bytes accepted by this named client. */
        private int maxRequestBytes = AiClient.DEFAULT_MAX_REQUEST_BYTES;

        /** Maximum bytes buffered for one response owned by this named client. */
        private int maxBufferedResponseBytes = AiClient.DEFAULT_MAX_BUFFERED_RESPONSE_BYTES;

        /** Maximum field bytes accepted in one stream event for this named client. */
        private int maxStreamEventBytes = AiClient.DEFAULT_MAX_STREAM_EVENT_BYTES;

        /** Maximum cumulative generated output bytes for this named client. */
        private int maxOutputBytes = AiClient.DEFAULT_MAX_OUTPUT_BYTES;

        /** Optional active-call limit used only by this named client. */
        private Integer maxConcurrentCalls;

        /** Optional waiting-call limit; requires an active limit and allows zero for fail-fast. */
        private Integer maxQueuedCalls;

        /** Retry policy used only by this named client. */
        private Retry retry = new Retry();

        /** Circuit breaker used only by this named client. */
        private CircuitBreaker circuitBreaker = new CircuitBreaker();

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getEmbeddingModel() {
            return embeddingModel;
        }

        public void setEmbeddingModel(String embeddingModel) {
            this.embeddingModel = embeddingModel;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public AiProvider getProvider() {
            return provider;
        }

        public void setProvider(AiProvider provider) {
            this.provider = provider == null ? AiProvider.OPENAI_COMPATIBLE : provider;
        }

        public AiProviderPreset getProviderPreset() {
            return providerPreset;
        }

        public void setProviderPreset(AiProviderPreset providerPreset) {
            this.providerPreset = providerPreset == null ? AiProviderPreset.OPENAI : providerPreset;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }

        public int getMaxRequestBytes() {
            return maxRequestBytes;
        }

        public void setMaxRequestBytes(int maxRequestBytes) {
            this.maxRequestBytes = maxRequestBytes;
        }

        public int getMaxBufferedResponseBytes() {
            return maxBufferedResponseBytes;
        }

        public void setMaxBufferedResponseBytes(int maxBufferedResponseBytes) {
            this.maxBufferedResponseBytes = maxBufferedResponseBytes;
        }

        public int getMaxStreamEventBytes() {
            return maxStreamEventBytes;
        }

        public void setMaxStreamEventBytes(int maxStreamEventBytes) {
            this.maxStreamEventBytes = maxStreamEventBytes;
        }

        public int getMaxOutputBytes() {
            return maxOutputBytes;
        }

        public void setMaxOutputBytes(int maxOutputBytes) {
            this.maxOutputBytes = maxOutputBytes;
        }

        public Integer getMaxConcurrentCalls() {
            return maxConcurrentCalls;
        }

        public void setMaxConcurrentCalls(Integer maxConcurrentCalls) {
            this.maxConcurrentCalls = maxConcurrentCalls;
        }

        public Integer getMaxQueuedCalls() {
            return maxQueuedCalls;
        }

        public void setMaxQueuedCalls(Integer maxQueuedCalls) {
            this.maxQueuedCalls = maxQueuedCalls;
        }

        public Retry getRetry() {
            return retry;
        }

        public void setRetry(Retry retry) {
            this.retry = retry == null ? new Retry() : retry;
        }

        public CircuitBreaker getCircuitBreaker() {
            return circuitBreaker;
        }

        public void setCircuitBreaker(CircuitBreaker circuitBreaker) {
            this.circuitBreaker = circuitBreaker == null ? new CircuitBreaker() : circuitBreaker;
        }

        String requireApiKey(String prefix) {
            return requireText(apiKey, prefix + ".api-key");
        }

        String requireModel(String prefix) {
            return requireText(model, prefix + ".model");
        }

        String embeddingModelOrDefault(String prefix) {
            if (embeddingModel == null) {
                return requireModel(prefix);
            }
            return requireText(embeddingModel, prefix + ".embedding-model");
        }

        String requireBaseUrl(String prefix) {
            return requireText(baseUrl, prefix + ".base-url");
        }

        Duration requireTimeout(String prefix) {
            if (timeout == null) {
                throw new IllegalStateException(prefix + ".timeout must not be null");
            }
            return timeout;
        }

        AiProvider requireProvider(String prefix) {
            if (provider == null) {
                throw new IllegalStateException(prefix + ".provider must not be null");
            }
            return provider;
        }

        AiProviderPreset requireProviderPreset(String prefix) {
            if (providerPreset == null) {
                throw new IllegalStateException(prefix + ".provider-preset must not be null");
            }
            return providerPreset;
        }
    }

    /**
     * Circuit breaker binding properties. The breaker remains disabled unless
     * explicitly enabled, preserving the core client's compatibility default.
     */
    public static class CircuitBreaker {
        /** Whether this client should reject calls during sustained outages. */
        private boolean enabled;

        /** Consecutive terminal failures required to open the circuit. */
        private int failureThreshold = 5;

        /** Cooldown before exactly one half-open recovery probe is allowed. */
        private Duration openDuration = Duration.ofSeconds(30);

        /** Optional failure statuses; omission uses the core policy defaults. */
        private Set<Integer> failureStatusCodes;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getFailureThreshold() {
            return failureThreshold;
        }

        public void setFailureThreshold(int failureThreshold) {
            this.failureThreshold = failureThreshold;
        }

        public Duration getOpenDuration() {
            return openDuration;
        }

        public void setOpenDuration(Duration openDuration) {
            this.openDuration = openDuration;
        }

        public Set<Integer> getFailureStatusCodes() {
            return failureStatusCodes;
        }

        public void setFailureStatusCodes(Set<Integer> failureStatusCodes) {
            this.failureStatusCodes = failureStatusCodes;
        }
    }

    /**
     * Retry binding properties.
     */
    public static class Retry {
        /**
         * Whether to enable retry handling for transient provider statuses.
         */
        private boolean enabled;

        /**
         * Total attempt count, including the original request.
         */
        private int maxAttempts = 3;

        /**
         * Delay before the first retry.
         */
        private Duration initialDelay = Duration.ofMillis(200);

        /**
         * Maximum exponential backoff delay.
         */
        private Duration maxDelay = Duration.ofSeconds(2);

        /** Whether to honor standard provider Retry-After response headers. */
        private boolean respectRetryAfter = true;

        /** Maximum delay accepted from a provider Retry-After header. */
        private Duration maxRetryAfter = Duration.ofSeconds(60);

        /** Proportional local-backoff jitter between zero and one. */
        private double jitterFactor;

        /** Optional per-client retry-token capacity; omission remains unbounded. */
        private Integer budgetCapacity;

        /**
         * HTTP statuses that should be retried before the attempt limit.
         */
        private Set<Integer> statusCodes;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public Duration getInitialDelay() {
            return initialDelay;
        }

        public void setInitialDelay(Duration initialDelay) {
            this.initialDelay = initialDelay;
        }

        public Duration getMaxDelay() {
            return maxDelay;
        }

        public void setMaxDelay(Duration maxDelay) {
            this.maxDelay = maxDelay;
        }

        public boolean isRespectRetryAfter() {
            return respectRetryAfter;
        }

        public void setRespectRetryAfter(boolean respectRetryAfter) {
            this.respectRetryAfter = respectRetryAfter;
        }

        public Duration getMaxRetryAfter() {
            return maxRetryAfter;
        }

        public void setMaxRetryAfter(Duration maxRetryAfter) {
            this.maxRetryAfter = maxRetryAfter;
        }

        public double getJitterFactor() {
            return jitterFactor;
        }

        public void setJitterFactor(double jitterFactor) {
            this.jitterFactor = jitterFactor;
        }

        public Integer getBudgetCapacity() {
            return budgetCapacity;
        }

        public void setBudgetCapacity(Integer budgetCapacity) {
            this.budgetCapacity = budgetCapacity;
        }

        public Set<Integer> getStatusCodes() {
            return statusCodes;
        }

        public void setStatusCodes(Set<Integer> statusCodes) {
            this.statusCodes = statusCodes;
        }
    }
}
