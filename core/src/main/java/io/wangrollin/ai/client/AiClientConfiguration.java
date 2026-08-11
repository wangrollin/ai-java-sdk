package io.wangrollin.ai.client;

import io.wangrollin.ai.internal.provider.AiProviderAdapter;
import io.wangrollin.ai.internal.provider.AnthropicProviderAdapter;
import io.wangrollin.ai.internal.provider.OpenAiCompatibleProviderAdapter;

import java.net.URI;
import java.time.Duration;

/**
 * Keeps construction-only normalization outside the already broad HTTP client.
 * Package visibility prevents these helpers from becoming an accidental public
 * configuration API while the builder remains the supported entry point.
 */
final class AiClientConfiguration {
    private AiClientConfiguration() {}

    static URI normalizeBaseUri(String baseUrl) {
        String value = requireText(baseUrl, "baseUrl");
        String withTrailingSlash = value.endsWith("/") ? value : value + "/";
        return URI.create(withTrailingSlash);
    }

    static String requireText(String value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    static Duration positiveDuration(Duration value, Duration defaultValue, String name) {
        Duration resolved = value == null ? defaultValue : value;
        if (resolved == null || resolved.isZero() || resolved.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return resolved;
    }

    static int positiveInt(Integer value, int defaultValue, String name) {
        int resolved = value == null ? defaultValue : value;
        if (resolved < 1) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return resolved;
    }

    static AiProviderAdapter providerAdapter(AiProvider provider) {
        // Keep protocol selection public and adapter classes internal so new
        // providers do not freeze the adapter SPI before it is mature.
        return switch (provider) {
            case OPENAI_COMPATIBLE -> new OpenAiCompatibleProviderAdapter();
            case ANTHROPIC -> new AnthropicProviderAdapter();
        };
    }
}
