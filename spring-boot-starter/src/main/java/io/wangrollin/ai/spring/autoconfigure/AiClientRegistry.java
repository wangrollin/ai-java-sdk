package io.wangrollin.ai.spring.autoconfigure;

import io.wangrollin.ai.client.AiClient;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable registry of the default and application-configured named SDK clients.
 *
 * <p>The registry gives Spring applications an explicit way to select a provider
 * boundary without dynamically registering an open-ended set of qualified beans.
 * Client names are configuration metadata only; they are never sent to providers.
 */
public final class AiClientRegistry {
    private static final Pattern CLIENT_NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    /** Stable name assigned to the existing starter-managed default client. */
    public static final String DEFAULT_CLIENT_NAME = "default";

    private final Map<String, AiClient> clients;

    /**
     * Creates a registry from an application-defined client map.
     *
     * <p>The map must contain {@link #DEFAULT_CLIENT_NAME}; all names use
     * lowercase kebab-case so configuration keys, diagnostics, and lookups use
     * one stable representation.
     *
     * @param clients clients keyed by their public registry names
     */
    public AiClientRegistry(Map<String, AiClient> clients) {
        Objects.requireNonNull(clients, "clients must not be null");
        if (!clients.containsKey(DEFAULT_CLIENT_NAME)) {
            throw new IllegalArgumentException("clients must contain the default client");
        }
        clients.forEach((name, client) -> {
            if (name == null || !CLIENT_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("client names must use lowercase kebab-case: " + name);
            }
            Objects.requireNonNull(client, "client '" + name + "' must not be null");
        });
        this.clients = Collections.unmodifiableMap(new LinkedHashMap<>(clients));
    }

    /**
     * Returns the client registered under the exact configured name.
     *
     * @param name client name, such as {@code default} or {@code embeddings}
     * @return configured SDK client
     * @throws IllegalArgumentException when no client uses the requested name
     */
    public AiClient get(String name) {
        Objects.requireNonNull(name, "name must not be null");
        AiClient client = clients.get(name);
        if (client == null) {
            throw new IllegalArgumentException(
                    "Unknown AI SDK client '" + name + "'; available clients: " + clients.keySet());
        }
        return client;
    }

    /**
     * Returns registered names in stable iteration order, with {@code default} first.
     *
     * @return immutable client-name set
     */
    public Set<String> names() {
        return clients.keySet();
    }
}
