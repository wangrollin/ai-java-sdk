package io.wangrollin.ai.spring.autoconfigure.actuate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Loads the build version from a filtered classpath resource.
 */
final class AiSdkVersion {
    private static final String RESOURCE = "/META-INF/ai-java-sdk.version";

    private AiSdkVersion() {
    }

    static String current() {
        try (InputStream input = AiSdkVersion.class.getResourceAsStream(RESOURCE)) {
            if (input == null) {
                return "unknown";
            }
            String version = new String(input.readAllBytes(), StandardCharsets.UTF_8).trim();
            return version.isEmpty() ? "unknown" : version;
        } catch (IOException ignored) {
            // Version visibility is diagnostic only and must never prevent application startup.
            return "unknown";
        }
    }
}
