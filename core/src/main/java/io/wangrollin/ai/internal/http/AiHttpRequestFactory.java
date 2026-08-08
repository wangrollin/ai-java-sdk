package io.wangrollin.ai.internal.http;

import io.wangrollin.ai.error.AiRequestTooLargeException;
import io.wangrollin.ai.internal.provider.ProviderRequestSpec;

import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

/**
 * Builds provider HTTP requests after enforcing transport-level invariants.
 *
 * <p>Keeping this work outside the already broad client centralizes header and
 * body handling for every API. The UTF-8 count runs before {@code ofString}
 * creates transport bytes, so an oversized serialized body is not copied again
 * or handed to the HTTP client.
 */
public final class AiHttpRequestFactory {
    private static final String API_KEY_HEADER_PLACEHOLDER = "{apiKey}";

    private final String apiKey;
    private final URI baseUri;
    private final Duration timeout;
    private final int maxRequestBytes;

    /**
     * Creates a request factory for one configured client.
     *
     * @param apiKey provider credential used to replace adapter placeholders
     * @param baseUri normalized provider base URI
     * @param timeout positive per-attempt timeout
     * @param maxRequestBytes positive serialized request limit
     */
    public AiHttpRequestFactory(
            String apiKey,
            URI baseUri,
            Duration timeout,
            int maxRequestBytes) {
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey must not be null");
        this.baseUri = Objects.requireNonNull(baseUri, "baseUri must not be null");
        this.timeout = Objects.requireNonNull(timeout, "timeout must not be null");
        if (maxRequestBytes < 1) {
            throw new IllegalArgumentException("maxRequestBytes must be positive");
        }
        this.maxRequestBytes = maxRequestBytes;
    }

    /**
     * Validates and builds one provider request without exposing its body.
     *
     * @param providerRequest adapter-produced request metadata and JSON body
     * @return JDK HTTP request ready for transport
     * @throws AiRequestTooLargeException when the UTF-8 body exceeds the limit
     */
    public HttpRequest create(ProviderRequestSpec providerRequest) {
        Objects.requireNonNull(providerRequest, "providerRequest must not be null");
        String body = providerRequest.body();
        long bodyBytes = utf8Length(body);
        if (bodyBytes > maxRequestBytes) {
            throw new AiRequestTooLargeException(maxRequestBytes, bodyBytes);
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(baseUri.resolve(providerRequest.relativePath()))
                .timeout(timeout)
                .header("Content-Type", "application/json");
        providerRequest.headers().forEach((name, value) ->
                builder.header(name, value.replace(API_KEY_HEADER_PLACEHOLDER, apiKey)));
        if (providerRequest.stream()) {
            builder.header("Accept", "text/event-stream");
        }
        return builder.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
    }

    /**
     * Counts exactly what the JDK UTF-8 string publisher will encode without
     * first allocating the encoded byte array. Unpaired UTF-16 surrogates use
     * the encoder's one-byte replacement, while valid pairs encode to four.
     */
    static long utf8Length(String value) {
        Objects.requireNonNull(value, "value must not be null");
        long bytes = 0;
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current <= 0x7f) {
                bytes++;
            } else if (current <= 0x7ff) {
                bytes += 2;
            } else if (Character.isHighSurrogate(current)
                    && index + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(index + 1))) {
                bytes += 4;
                index++;
            } else if (Character.isSurrogate(current)) {
                bytes++;
            } else {
                bytes += 3;
            }
        }
        return bytes;
    }
}
