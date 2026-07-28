package io.wangrollin.ai.examples.triage.job;

import io.wangrollin.ai.examples.triage.SupportTicketTriageService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Wires the replaceable queue boundary used by the asynchronous example.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(TriageJobProperties.class)
class TriageJobConfiguration {
    @Bean
    TriageJobQueue triageJobQueue(TriageJobProperties properties) {
        return new InMemoryTriageJobQueue(properties.getCapacity());
    }

    @Bean
    InMemoryTriageJobStore triageJobStore(TriageJobProperties properties) {
        return new InMemoryTriageJobStore(properties.getCapacity());
    }

    @Bean
    TriageJobCoordinator triageJobCoordinator(TriageJobQueue queue, InMemoryTriageJobStore store) {
        return new TriageJobCoordinator(queue, store);
    }

    @Bean
    TriageJobWorker triageJobWorker(
            TriageJobQueue queue,
            InMemoryTriageJobStore store,
            SupportTicketTriageService triageService) {
        return new TriageJobWorker(queue, store, triageService);
    }
}
