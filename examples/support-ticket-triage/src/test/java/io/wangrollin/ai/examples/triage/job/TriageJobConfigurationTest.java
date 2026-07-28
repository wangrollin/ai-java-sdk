package io.wangrollin.ai.examples.triage.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.wangrollin.ai.examples.triage.SupportTicketTriageService;
import io.wangrollin.ai.testing.FakeAiClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class TriageJobConfigurationTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TriageJobConfiguration.class, ServiceConfiguration.class);

    @Test
    void bindsLocalCapacityAndCreatesReplaceableJobBoundary() {
        contextRunner
                .withPropertyValues(
                        "triage.jobs.capacity=7",
                        "triage.jobs.poll-delay-ms=250")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(TriageJobOperations.class);
                    TriageJobProperties properties = context.getBean(TriageJobProperties.class);
                    assertThat(properties.getCapacity()).isEqualTo(7);
                    assertThat(properties.getPollDelayMs()).isEqualTo(250);
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class ServiceConfiguration {
        @Bean
        SupportTicketTriageService triageService() {
            return new SupportTicketTriageService(FakeAiClient.builder().build(), new ObjectMapper());
        }
    }
}
