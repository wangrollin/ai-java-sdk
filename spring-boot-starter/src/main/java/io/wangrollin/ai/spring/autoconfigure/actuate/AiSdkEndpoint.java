package io.wangrollin.ai.spring.autoconfigure.actuate;

import io.wangrollin.ai.client.AiProvider;
import io.wangrollin.ai.spring.autoconfigure.AiSdkProperties;
import org.springframework.boot.actuate.endpoint.Access;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Read-only Actuator endpoint exposing metadata-safe SDK configuration information.
 */
@Endpoint(id = "aisdk", defaultAccess = Access.READ_ONLY)
final class AiSdkEndpoint {
    private static final List<String> OPEN_AI_COMPATIBLE_CAPABILITIES = List.of(
            "chat", "streaming", "tool-calling", "json-output", "responses-api", "embeddings");
    private static final List<String> ANTHROPIC_CAPABILITIES = List.of(
            "chat", "streaming", "tool-calling");

    private final AiSdkProperties properties;
    private final String sdkVersion;

    AiSdkEndpoint(AiSdkProperties properties, String sdkVersion) {
        this.properties = properties;
        this.sdkVersion = sdkVersion;
    }

    /**
     * Returns the effective protocol-level SDK capabilities and safe configuration switches.
     *
     * <p>The capability list describes the local SDK adapter, not live compatibility evidence for
     * the configured preset or model. Provider availability belongs in application-owned health
     * checks where call cost, rate limits, and failure policy can be chosen explicitly.
     *
     * @return immutable metadata-safe endpoint response
     */
    @ReadOperation
    public Map<String, Object> status() {
        AiProvider provider = properties.getProvider();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("sdkVersion", sdkVersion);
        status.put("provider", externalName(provider));
        status.put("preset", externalName(properties.getProviderPreset()));
        status.put("sdkCapabilities", capabilities(provider));
        status.put("retryEnabled", properties.getRetry().isEnabled());
        status.put("namedClients", namedClients());
        return Map.copyOf(status);
    }

    private Map<String, Map<String, Object>> namedClients() {
        Map<String, Map<String, Object>> clients = new LinkedHashMap<>();
        properties.getClients().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> clients.put(entry.getKey(), clientStatus(entry.getValue())));
        return Collections.unmodifiableMap(clients);
    }

    private static Map<String, Object> clientStatus(AiSdkProperties.Client client) {
        AiProvider provider = client.getProvider();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("provider", externalName(provider));
        status.put("preset", externalName(client.getProviderPreset()));
        status.put("sdkCapabilities", capabilities(provider));
        status.put("retryEnabled", client.getRetry().isEnabled());
        return Map.copyOf(status);
    }

    private static List<String> capabilities(AiProvider provider) {
        return provider == AiProvider.ANTHROPIC
                ? ANTHROPIC_CAPABILITIES
                : OPEN_AI_COMPATIBLE_CAPABILITIES;
    }

    private static String externalName(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
