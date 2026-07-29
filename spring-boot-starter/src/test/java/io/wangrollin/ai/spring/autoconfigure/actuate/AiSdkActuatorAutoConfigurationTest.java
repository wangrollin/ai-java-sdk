package io.wangrollin.ai.spring.autoconfigure.actuate;

import io.wangrollin.ai.client.AiChatClient;
import io.wangrollin.ai.spring.autoconfigure.AiSdkAutoConfiguration;
import io.wangrollin.ai.testing.FakeAiClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AiSdkActuatorAutoConfigurationTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    AiSdkAutoConfiguration.class,
                    AiSdkActuatorAutoConfiguration.class))
            .withPropertyValues(
                    "ai.sdk.api-key=secret-test-key",
                    "ai.sdk.model=secret-generation-model",
                    "ai.sdk.embedding-model=secret-embedding-model",
                    "ai.sdk.base-url=https://internal.example.test/provider",
                    "ai.sdk.timeout=17s");

    @Test
    void exposesOnlyTheMinimalSafeOpenAiCompatibleSummary() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(AiSdkEndpoint.class);

            Map<String, Object> status = context.getBean(AiSdkEndpoint.class).status();

            assertThat(status).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "sdkVersion", "0.3.0-SNAPSHOT",
                    "provider", "openai-compatible",
                    "preset", "openai",
                    "sdkCapabilities", List.of(
                            "chat", "streaming", "tool-calling", "json-output", "responses-api", "embeddings"),
                    "retryEnabled", false,
                    "namedClients", Map.of()));
            assertThat(status.toString())
                    .doesNotContain("secret-test-key")
                    .doesNotContain("secret-generation-model")
                    .doesNotContain("secret-embedding-model")
                    .doesNotContain("internal.example.test")
                    .doesNotContain("17s");
        });
    }

    @Test
    void exposesSafeNamedClientMetadataWithoutOperationalConfiguration() {
        contextRunner
                .withPropertyValues(
                        "ai.sdk.clients.embeddings.api-key=secret-named-key",
                        "ai.sdk.clients.embeddings.model=secret-named-generation-model",
                        "ai.sdk.clients.embeddings.embedding-model=secret-named-embedding-model",
                        "ai.sdk.clients.embeddings.base-url=https://named.internal.example.test/provider",
                        "ai.sdk.clients.embeddings.provider=openai-compatible",
                        "ai.sdk.clients.embeddings.provider-preset=deepseek",
                        "ai.sdk.clients.embeddings.timeout=23s",
                        "ai.sdk.clients.embeddings.retry.enabled=true")
                .run(context -> {
                    Map<String, Object> status = context.getBean(AiSdkEndpoint.class).status();

                    assertThat(status).containsEntry("namedClients", Map.of(
                            "embeddings", Map.of(
                                    "provider", "openai-compatible",
                                    "preset", "deepseek",
                                    "sdkCapabilities", List.of(
                                            "chat", "streaming", "tool-calling", "json-output",
                                            "responses-api", "embeddings"),
                                    "retryEnabled", true)));
                    assertThat(status.toString())
                            .doesNotContain("secret-named-key")
                            .doesNotContain("secret-named-generation-model")
                            .doesNotContain("secret-named-embedding-model")
                            .doesNotContain("named.internal.example.test")
                            .doesNotContain("23s");
                });
    }

    @Test
    void reportsAnthropicCapabilitiesAndRetryState() {
        contextRunner
                .withPropertyValues(
                        "ai.sdk.provider=anthropic",
                        "ai.sdk.provider-preset=anthropic",
                        "ai.sdk.retry.enabled=true")
                .run(context -> assertThat(context.getBean(AiSdkEndpoint.class).status())
                        .containsEntry("provider", "anthropic")
                        .containsEntry("preset", "anthropic")
                        .containsEntry("sdkCapabilities", List.of("chat", "streaming", "tool-calling"))
                        .containsEntry("retryEnabled", true));
    }

    @Test
    void usesTheStableLowercaseEndpointId() {
        Endpoint endpoint = AiSdkEndpoint.class.getAnnotation(Endpoint.class);

        assertThat(endpoint.id()).isEqualTo("aisdk");
    }

    @Test
    void backsOffWhenTheApplicationProvidesItsOwnClient() {
        contextRunner
                .withUserConfiguration(UserClientConfiguration.class)
                .run(context -> assertThat(context).doesNotHaveBean(AiSdkEndpoint.class));
    }

    @Test
    void backsOffWhenActuatorIsNotOnTheClasspath() {
        contextRunner
                .withClassLoader(new FilteredClassLoader(Endpoint.class))
                .run(context -> assertThat(context).doesNotHaveBean(AiSdkEndpoint.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class UserClientConfiguration {
        @Bean
        AiChatClient userChatClient() {
            return FakeAiClient.builder().chatResponse("user response").build();
        }
    }
}
