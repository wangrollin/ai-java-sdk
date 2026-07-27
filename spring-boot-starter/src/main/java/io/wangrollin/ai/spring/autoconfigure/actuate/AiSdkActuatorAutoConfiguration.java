package io.wangrollin.ai.spring.autoconfigure.actuate;

import io.wangrollin.ai.spring.autoconfigure.AiSdkAutoConfiguration;
import io.wangrollin.ai.spring.autoconfigure.AiSdkProperties;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Optional Actuator integration for the client created by {@link AiSdkAutoConfiguration}.
 *
 * <p>The endpoint reports only a conservative configuration summary. In particular, it does not
 * perform provider calls or expose credentials, endpoint URLs, model names, timeouts, prompts, or
 * model output. Applications therefore get useful operational visibility without turning a local
 * configuration check into a misleading remote health claim.
 */
@AutoConfiguration(after = AiSdkAutoConfiguration.class)
@ConditionalOnClass(Endpoint.class)
@ConditionalOnBean(name = "aiClient")
public class AiSdkActuatorAutoConfiguration {
    /**
     * Creates the optional Actuator auto-configuration.
     */
    public AiSdkActuatorAutoConfiguration() {
    }

    @Bean
    @ConditionalOnMissingBean(name = "aiSdkEndpoint")
    AiSdkEndpoint aiSdkEndpoint(AiSdkProperties properties) {
        return new AiSdkEndpoint(properties, AiSdkVersion.current());
    }
}
