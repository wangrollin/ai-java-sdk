package io.wangrollin.ai.spring.autoconfigure;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.client.AiChatClient;
import io.wangrollin.ai.client.AiClient;
import io.wangrollin.ai.client.AiEmbeddingClient;
import io.wangrollin.ai.client.AiResponseClient;
import io.wangrollin.ai.diagnostic.AiPayloadDiagnosticsListener;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.diagnostic.AiPayloadRequestEvent;
import io.wangrollin.ai.diagnostic.AiRedactionPolicy;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.error.AiStreamEventTooLargeException;
import io.wangrollin.ai.event.AiEventListener;
import io.wangrollin.ai.event.AiRequestEvent;
import io.wangrollin.ai.testing.FakeAiClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiSdkAutoConfigurationTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AiSdkAutoConfiguration.class));

    private HttpServer server;
    private HttpServer secondaryServer;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
        if (secondaryServer != null) {
            secondaryServer.stop(0);
        }
    }

    @Test
    void createsAiClientForAllNarrowInterfaces() throws Exception {
        startServer(exchange -> {
            if ("/embeddings".equals(exchange.getRequestURI().getPath())) {
                respond(exchange, 200, """
                        {"data":[{"index":0,"embedding":[0.1,0.2]}]}
                        """);
                return;
            }
            respond(exchange, 200, """
                    {"choices":[{"message":{"content":"ok"}}]}
                    """);
        });

        contextRunner
                .withPropertyValues(requiredProperties())
                .run(context -> {
                    assertTrue(context.containsBean("aiClient"));
                    AiClient client = context.getBean(AiClient.class);
                    assertSame(client, context.getBean(AiChatClient.class));
                    assertSame(client, context.getBean(AiResponseClient.class));
                    assertSame(client, context.getBean(AiEmbeddingClient.class));
                    AiClientRegistry registry = context.getBean(AiClientRegistry.class);
                    assertEquals(List.of("default"), List.copyOf(registry.names()));
                    assertSame(client, registry.get("default"));

                    String text = context.getBean(AiChatClient.class)
                            .chat(ChatRequest.builder()
                                    .message(ChatMessage.user("Hello"))
                                    .build())
                            .text();
                    assertEquals("ok", text);
                    assertEquals(1, context.getBean(AiEmbeddingClient.class)
                            .embed(EmbeddingRequest.builder().input("document").build())
                            .embeddings().size());
                });
    }

    @Test
    void createsIndependentNamedClientsInStableOrder() throws Exception {
        AtomicReference<String> defaultBody = new AtomicReference<>();
        AtomicReference<String> namedBody = new AtomicReference<>();
        AtomicReference<String> namedAuthorization = new AtomicReference<>();
        startServer(exchange -> {
            defaultBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, """
                    {"choices":[{"message":{"content":"default"}}]}
                    """);
        });
        startSecondaryServer(exchange -> {
            namedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            namedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200, """
                    {"data":[{"index":0,"embedding":[0.1,0.2]}]}
                    """);
        });

        contextRunner
                .withUserConfiguration(ObservedClientConfiguration.class)
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.clients.zeta.api-key=zeta-key",
                        "ai.sdk.clients.zeta.base-url=" + secondaryBaseUrl(),
                        "ai.sdk.clients.zeta.model=zeta-model",
                        "ai.sdk.clients.alpha.api-key=named-key",
                        "ai.sdk.clients.alpha.base-url=" + secondaryBaseUrl(),
                        "ai.sdk.clients.alpha.model=named-generation-model",
                        "ai.sdk.clients.alpha.embedding-model=named-embedding-model")
                .run(context -> {
                    AiClientRegistry registry = context.getBean(AiClientRegistry.class);
                    assertEquals(List.of("default", "alpha", "zeta"), List.copyOf(registry.names()));

                    registry.get("default").chat(ChatRequest.builder()
                            .message(ChatMessage.user("default request"))
                            .build());
                    registry.get("alpha").embed(EmbeddingRequest.builder()
                            .input("named request")
                            .build());

                    assertTrue(defaultBody.get().contains("\"model\":\"test-model\""));
                    assertTrue(namedBody.get().contains("\"model\":\"named-embedding-model\""));
                    assertEquals("Bearer named-key", namedAuthorization.get());
                    assertEquals(2, context.getBean(ObservedClientConfiguration.class).eventStarts.get());
                });
    }

    @Test
    void failsFastForIncompleteNamedClientConfiguration() throws Exception {
        startServer(exchange -> respond(exchange, 200, "{}"));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.clients.embeddings.api-key=named-key",
                        "ai.sdk.clients.embeddings.base-url=http://localhost")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "ai.sdk.clients.embeddings.model must be configured")));
    }

    @Test
    void rejectsReservedNamedClientAndUnknownLookup() throws Exception {
        startServer(exchange -> respond(exchange, 200, "{}"));

        contextRunner
                .withPropertyValues(requiredProperties())
                .run(context -> {
                    AiClientRegistry registry = context.getBean(AiClientRegistry.class);
                    IllegalArgumentException failure = assertThrows(
                            IllegalArgumentException.class,
                            () -> registry.get("missing"));
                    assertTrue(failure.getMessage().contains("available clients: [default]"));
                });

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.clients.default.api-key=named-key",
                        "ai.sdk.clients.default.base-url=http://localhost",
                        "ai.sdk.clients.default.model=named-model")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "ai.sdk.clients.default is reserved")));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.clients[Bad_Name].api-key=named-key",
                        "ai.sdk.clients[Bad_Name].base-url=http://localhost",
                        "ai.sdk.clients[Bad_Name].model=named-model")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "names must use lowercase kebab-case")));
    }

    @Test
    void appliesNamedClientRetryPolicyIndependently() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        startServer(exchange -> respond(exchange, 200, "{}"));
        startSecondaryServer(exchange -> {
            if (attempts.incrementAndGet() == 1) {
                respond(exchange, 503, """
                        {"error":{"message":"temporary","type":"server_error","code":"temporary"}}
                        """);
                return;
            }
            respond(exchange, 200, """
                    {"choices":[{"message":{"content":"retried"}}]}
                    """);
        });

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.clients.retrying.api-key=named-key",
                        "ai.sdk.clients.retrying.base-url=" + secondaryBaseUrl(),
                        "ai.sdk.clients.retrying.model=named-model",
                        "ai.sdk.clients.retrying.retry.enabled=true",
                        "ai.sdk.clients.retrying.retry.max-attempts=2",
                        "ai.sdk.clients.retrying.retry.initial-delay=0ms",
                        "ai.sdk.clients.retrying.retry.max-delay=0ms",
                        "ai.sdk.clients.retrying.retry.budget-capacity=1",
                        "ai.sdk.clients.retrying.retry.status-codes=503")
                .run(context -> {
                    String text = context.getBean(AiClientRegistry.class)
                            .get("retrying")
                            .chat(ChatRequest.builder().message(ChatMessage.user("retry")).build())
                            .text();

                    assertEquals("retried", text);
                    assertEquals(2, attempts.get());
                });
    }

    @Test
    void backsOffWhenApplicationProvidesClientRegistry() throws Exception {
        startServer(exchange -> respond(exchange, 200, "{}"));

        contextRunner
                .withUserConfiguration(UserRegistryConfiguration.class)
                .withPropertyValues(requiredProperties())
                .run(context -> {
                    assertSame(
                            UserRegistryConfiguration.REGISTRY,
                            context.getBean(AiClientRegistry.class));
                    assertEquals(1, context.getBeansOfType(AiClientRegistry.class).size());
                });
    }

    @Test
    void appliesDedicatedEmbeddingModelWithoutChangingChatDefault() throws Exception {
        AtomicReference<String> chatBody = new AtomicReference<>();
        AtomicReference<String> embeddingBody = new AtomicReference<>();
        startServer(exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if ("/embeddings".equals(exchange.getRequestURI().getPath())) {
                embeddingBody.set(body);
                respond(exchange, 200, """
                        {"data":[{"index":0,"embedding":[0.1,0.2]}]}
                        """);
                return;
            }
            chatBody.set(body);
            respond(exchange, 200, """
                    {"choices":[{"message":{"content":"ok"}}]}
                    """);
        });

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues("ai.sdk.embedding-model=embedding-test")
                .run(context -> {
                    context.getBean(AiChatClient.class).chat(ChatRequest.builder()
                            .message(ChatMessage.user("Hello"))
                            .build());
                    context.getBean(AiEmbeddingClient.class).embed(EmbeddingRequest.builder()
                            .input("document")
                            .build());

                    assertTrue(chatBody.get().contains("\"model\":\"test-model\""));
                    assertTrue(embeddingBody.get().contains("\"model\":\"embedding-test\""));
                });
    }

    @Test
    void failsFastWhenEmbeddingModelIsBlank() {
        contextRunner
                .withPropertyValues(
                        "ai.sdk.api-key=test-key",
                        "ai.sdk.base-url=http://localhost",
                        "ai.sdk.model=test-model",
                        "ai.sdk.embedding-model=")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "ai.sdk.embedding-model must be configured")));
    }

    @Test
    void failsFastWhenRequiredConfigurationIsMissing() {
        contextRunner
                .withPropertyValues(
                        "ai.sdk.api-key=test-key",
                        "ai.sdk.base-url=http://localhost")
                .run(context -> {
                    assertTrue(hasCauseMessage(context.getStartupFailure(), "ai.sdk.model must be configured"));
                });
    }

    @Test
    void bindsExplicitOpenAiCompatibleProvider() throws Exception {
        startServer(exchange -> respond(exchange, 200, """
                {"choices":[{"message":{"content":"ok"}}]}
                """));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues("ai.sdk.provider=openai-compatible")
                .run(context -> {
                    String text = context.getBean(AiChatClient.class)
                            .chat(ChatRequest.builder()
                                    .message(ChatMessage.user("Hello"))
                                    .build())
                            .text();

                    assertEquals("ok", text);
                });
    }

    @Test
    void failsFastWhenBaseUrlIsMissing() {
        contextRunner
                .withPropertyValues(
                        "ai.sdk.api-key=test-key",
                        "ai.sdk.model=test-model",
                        "ai.sdk.provider-preset=deepseek")
                .run(context -> {
                    assertTrue(hasCauseMessage(context.getStartupFailure(), "ai.sdk.base-url must be configured"));
                });
    }

    @Test
    void explicitBaseUrlOverridesProviderPreset() throws Exception {
        startServer(exchange -> respond(exchange, 200, """
                {"choices":[{"message":{"content":"ok"}}]}
                """));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues("ai.sdk.provider-preset=deepseek")
                .run(context -> {
                    String text = context.getBean(AiChatClient.class)
                            .chat(ChatRequest.builder()
                                    .message(ChatMessage.user("Hello"))
                                    .build())
                            .text();

                    assertEquals("ok", text);
                });
    }

    @Test
    void failsFastWhenProviderConfigurationIsInvalid() {
        contextRunner
                .withPropertyValues(
                        "ai.sdk.api-key=test-key",
                        "ai.sdk.model=test-model",
                        "ai.sdk.provider=unknown")
                .run(context -> {
                    assertTrue(hasCauseMessage(context.getStartupFailure(), "ai.sdk.provider"));
                });
    }

    @Test
    void backsOffWhenApplicationProvidesSdkClient() {
        contextRunner
                .withUserConfiguration(UserClientConfiguration.class)
                .withPropertyValues(
                        "ai.sdk.api-key=test-key",
                        "ai.sdk.model=test-model")
                .run(context -> {
                    assertSame(UserClientConfiguration.CLIENT, context.getBean("userChatClient"));
                    assertEquals(1, context.getBeansOfType(AiChatClient.class).size());
                    assertEquals(0, context.getBeansOfType(AiClient.class).size());
                });
    }

    @Test
    void appliesOptionalInfrastructureBeans() throws Exception {
        startServer(exchange -> respond(exchange, 200, """
                {"choices":[{"message":{"content":"ok"}}]}
                """));

        contextRunner
                .withUserConfiguration(ObservedClientConfiguration.class)
                .withPropertyValues(requiredProperties())
                .run(context -> {
                    context.getBean(AiChatClient.class).chat(ChatRequest.builder()
                            .message(ChatMessage.user("Hello"))
                            .build());

                    ObservedClientConfiguration configuration = context.getBean(ObservedClientConfiguration.class);
                    assertEquals(1, configuration.eventStarts.get());
                    assertEquals(1, configuration.payloadRequests.get());
                });
    }

    @Test
    void retryConfigurationControlsTransientStatusRetries() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        startServer(exchange -> {
            if (attempts.incrementAndGet() == 1) {
                respond(exchange, 503, """
                        {"error":{"message":"temporary","type":"server_error","code":"temporary"}}
                        """);
                return;
            }
            respond(exchange, 200, """
                    {"choices":[{"message":{"content":"ok"}}]}
                    """);
        });

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.retry.enabled=true",
                        "ai.sdk.retry.max-attempts=2",
                        "ai.sdk.retry.initial-delay=0ms",
                        "ai.sdk.retry.max-delay=0ms",
                        "ai.sdk.retry.budget-capacity=1",
                        "ai.sdk.retry.status-codes=503")
                .run(context -> {
                    String text = context.getBean(AiChatClient.class)
                            .chat(ChatRequest.builder()
                                    .message(ChatMessage.user("Hello"))
                                    .build())
                            .text();

                    assertEquals("ok", text);
                    assertEquals(2, attempts.get());
                });
    }

    @Test
    void zeroRetryBudgetSuppressesConfiguredRetries() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        startServer(exchange -> {
            attempts.incrementAndGet();
            respond(exchange, 503, """
                    {"error":{"message":"temporary","type":"server_error","code":"temporary"}}
                    """);
        });

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.retry.enabled=true",
                        "ai.sdk.retry.max-attempts=3",
                        "ai.sdk.retry.initial-delay=0ms",
                        "ai.sdk.retry.max-delay=0ms",
                        "ai.sdk.retry.budget-capacity=0",
                        "ai.sdk.retry.status-codes=503")
                .run(context -> {
                    assertThrows(AiException.class, () -> context.getBean(AiChatClient.class)
                            .chat(ChatRequest.builder()
                                    .message(ChatMessage.user("Hello"))
                                    .build()));
                    assertEquals(1, attempts.get());
                });
    }

    @Test
    void bindsSmartRetryConfiguration() {
        String[] offlineProperties = {
                "ai.sdk.api-key=test-key",
                "ai.sdk.model=test-model",
                "ai.sdk.base-url=https://example.invalid/v1"
        };

        contextRunner
                .withPropertyValues(offlineProperties)
                .withPropertyValues(
                        "ai.sdk.retry.enabled=true",
                        "ai.sdk.retry.respect-retry-after=false",
                        "ai.sdk.retry.max-retry-after=15s",
                        "ai.sdk.retry.jitter-factor=0.4",
                        "ai.sdk.retry.budget-capacity=7")
                .run(context -> {
                    AiSdkProperties.Retry retry = context.getBean(AiSdkProperties.class).getRetry();

                    assertFalse(retry.isRespectRetryAfter());
                    assertEquals(Duration.ofSeconds(15), retry.getMaxRetryAfter());
                    assertEquals(0.4, retry.getJitterFactor());
                    assertEquals(7, retry.getBudgetCapacity());
                });

        contextRunner
                .withPropertyValues(offlineProperties)
                .withPropertyValues(
                        "ai.sdk.retry.enabled=true",
                        "ai.sdk.retry.budget-capacity=-1")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "retryBudgetCapacity must not be negative")));

        contextRunner
                .withPropertyValues(offlineProperties)
                .withPropertyValues(
                        "ai.sdk.clients.batch.api-key=batch-key",
                        "ai.sdk.clients.batch.base-url=https://example.invalid/v1",
                        "ai.sdk.clients.batch.model=batch-model",
                        "ai.sdk.clients.batch.retry.enabled=true",
                        "ai.sdk.clients.batch.retry.budget-capacity=-1")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "retryBudgetCapacity must not be negative")));
    }

    @Test
    void bindsIndependentRequestLimitsAndRejectsInvalidValues() {
        String[] offlineProperties = {
                "ai.sdk.api-key=test-key",
                "ai.sdk.model=test-model",
                "ai.sdk.base-url=https://example.invalid/v1",
                "ai.sdk.max-request-bytes=1024"
        };

        contextRunner
                .withPropertyValues(offlineProperties)
                .withPropertyValues(
                        "ai.sdk.clients.batch.api-key=batch-key",
                        "ai.sdk.clients.batch.base-url=https://example.invalid/v1",
                        "ai.sdk.clients.batch.model=batch-model",
                        "ai.sdk.clients.batch.max-request-bytes=2048")
                .run(context -> {
                    AiSdkProperties properties = context.getBean(AiSdkProperties.class);
                    assertEquals(1024, properties.getMaxRequestBytes());
                    assertEquals(2048, properties.getClients().get("batch").getMaxRequestBytes());
                    assertEquals(List.of("default", "batch"),
                            List.copyOf(context.getBean(AiClientRegistry.class).names()));
                });

        contextRunner
                .withPropertyValues(offlineProperties)
                .withPropertyValues("ai.sdk.max-request-bytes=0")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "maxRequestBytes must be positive")));

        contextRunner
                .withPropertyValues(offlineProperties)
                .withPropertyValues(
                        "ai.sdk.clients.batch.api-key=batch-key",
                        "ai.sdk.clients.batch.base-url=https://example.invalid/v1",
                        "ai.sdk.clients.batch.model=batch-model",
                        "ai.sdk.clients.batch.max-request-bytes=0")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "maxRequestBytes must be positive")));
    }

    @Test
    void bindsIndependentResourceLimitsAndRejectsInvalidValues() throws Exception {
        String streamedText = "x".repeat(500);
        startServer(exchange -> respond(exchange, 200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"" + streamedText
                        + "\"},\"finish_reason\":null}]}\n\n"));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.max-concurrent-calls=2",
                        "ai.sdk.max-queued-calls=4",
                        "ai.sdk.max-buffered-response-bytes=1024",
                        "ai.sdk.max-stream-event-bytes=512",
                        "ai.sdk.clients.batch.api-key=batch-key",
                        "ai.sdk.clients.batch.base-url=" + baseUrl(),
                        "ai.sdk.clients.batch.model=batch-model",
                        "ai.sdk.clients.batch.max-concurrent-calls=3",
                        "ai.sdk.clients.batch.max-queued-calls=5",
                        "ai.sdk.clients.batch.max-buffered-response-bytes=2048",
                        "ai.sdk.clients.batch.max-stream-event-bytes=768")
                .run(context -> {
                    AiSdkProperties properties = context.getBean(AiSdkProperties.class);
                    assertEquals(2, properties.getMaxConcurrentCalls());
                    assertEquals(4, properties.getMaxQueuedCalls());
                    assertEquals(1024, properties.getMaxBufferedResponseBytes());
                    assertEquals(512, properties.getMaxStreamEventBytes());
                    assertEquals(3, properties.getClients().get("batch").getMaxConcurrentCalls());
                    assertEquals(5, properties.getClients().get("batch").getMaxQueuedCalls());
                    assertEquals(2048, properties.getClients().get("batch").getMaxBufferedResponseBytes());
                    assertEquals(768, properties.getClients().get("batch").getMaxStreamEventBytes());
                    AiClientRegistry registry = context.getBean(AiClientRegistry.class);
                    assertEquals(List.of("default", "batch"), List.copyOf(registry.names()));
                    ChatRequest request = ChatRequest.builder().message(ChatMessage.user("Hello")).build();
                    try (ChatStream stream = registry.get("default").stream(request)) {
                        assertThrows(AiStreamEventTooLargeException.class, () -> stream.iterator().hasNext());
                    }
                    try (ChatStream stream = registry.get("batch").stream(request)) {
                        assertEquals(streamedText, stream.iterator().next().text());
                    }
                });

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues("ai.sdk.max-buffered-response-bytes=0")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "maxBufferedResponseBytes must be positive")));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues("ai.sdk.max-stream-event-bytes=0")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "maxStreamEventBytes must be positive")));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues("ai.sdk.max-concurrent-calls=0")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "maxConcurrentCalls must be positive")));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues("ai.sdk.max-queued-calls=1")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "maxQueuedCalls requires maxConcurrentCalls")));

        contextRunner
                .withPropertyValues(requiredProperties())
                .withPropertyValues(
                        "ai.sdk.max-concurrent-calls=1",
                        "ai.sdk.max-queued-calls=-1")
                .run(context -> assertTrue(hasCauseMessage(
                        context.getStartupFailure(), "maxQueuedCalls must not be negative")));
    }

    private String[] requiredProperties() {
        return new String[] {
                "ai.sdk.api-key=test-key",
                "ai.sdk.model=test-model",
                "ai.sdk.base-url=" + baseUrl()
        };
    }

    private String baseUrl() {
        if (server == null) {
            throw new IllegalStateException("test server must be started before building properties");
        }
        return "http://localhost:" + server.getAddress().getPort() + "/";
    }

    private String secondaryBaseUrl() {
        if (secondaryServer == null) {
            throw new IllegalStateException("secondary test server must be started before building properties");
        }
        return "http://localhost:" + secondaryServer.getAddress().getPort() + "/";
    }

    private static boolean hasCauseMessage(Throwable failure, String message) {
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains(message)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void startServer(ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            try {
                handler.handle(exchange);
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
        });
        server.start();
    }

    private void startSecondaryServer(ExchangeHandler handler) throws IOException {
        secondaryServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        secondaryServer.createContext("/", exchange -> {
            try {
                handler.handle(exchange);
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
        });
        secondaryServer.start();
    }

    private static void respond(HttpExchange exchange, int statusCode, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }

    @Configuration(proxyBeanMethods = false)
    static class UserClientConfiguration {
        static final FakeAiClient CLIENT = FakeAiClient.builder()
                .chatResponse("user")
                .responseResult("user")
                .build();

        @Bean
        AiChatClient userChatClient() {
            return CLIENT;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ObservedClientConfiguration {
        private final AtomicInteger eventStarts = new AtomicInteger();
        private final AtomicInteger payloadRequests = new AtomicInteger();

        @Bean
        AiEventListener aiEventListener() {
            return new AiEventListener() {
                @Override
                public void requestStarted(AiRequestEvent event) {
                    eventStarts.incrementAndGet();
                }
            };
        }

        @Bean
        AiPayloadDiagnosticsListener payloadDiagnosticsListener() {
            return new AiPayloadDiagnosticsListener() {
                @Override
                public void requestPayload(AiPayloadRequestEvent event) {
                    payloadRequests.incrementAndGet();
                }
            };
        }

        @Bean
        AiRedactionPolicy aiRedactionPolicy() {
            return AiRedactionPolicy.defaultPolicy();
        }

        @Bean
        HttpClient httpClient() {
            return HttpClient.newHttpClient();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserRegistryConfiguration {
        private static final AiClient CUSTOM_CLIENT = AiClient.builder()
                .apiKey("custom-key")
                .baseUrl("http://localhost")
                .defaultModel("custom-model")
                .build();
        private static final AiClientRegistry REGISTRY = new AiClientRegistry(Map.of(
                AiClientRegistry.DEFAULT_CLIENT_NAME, CUSTOM_CLIENT));

        @Bean
        AiClientRegistry userAiClientRegistry() {
            return REGISTRY;
        }
    }
}
