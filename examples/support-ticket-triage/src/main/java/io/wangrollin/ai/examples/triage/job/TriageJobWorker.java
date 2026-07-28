package io.wangrollin.ai.examples.triage.job;

import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.examples.triage.SupportTicketTriageService;
import io.wangrollin.ai.examples.triage.TicketTriageException;
import io.wangrollin.ai.examples.triage.TriageResult;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.Objects;

/**
 * Polls one queued job at a time and records only safe terminal metadata.
 *
 * <p>The SDK's retry policy remains responsible for retries within the provider
 * call. This example does not add message redelivery because production retry,
 * idempotency, and dead-letter policy belong to the application's real broker.
 */
final class TriageJobWorker {
    static final String INVALID_AI_RESPONSE = "invalid_ai_response";
    static final String AI_PROVIDER_UNAVAILABLE = "ai_provider_unavailable";
    static final String TRIAGE_FAILED = "triage_failed";

    private final TriageJobQueue queue;
    private final InMemoryTriageJobStore store;
    private final SupportTicketTriageService triageService;

    TriageJobWorker(
            TriageJobQueue queue,
            InMemoryTriageJobStore store,
            SupportTicketTriageService triageService) {
        this.queue = Objects.requireNonNull(queue, "queue must not be null");
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.triageService = Objects.requireNonNull(triageService, "triageService must not be null");
    }

    @Scheduled(fixedDelayString = "${triage.jobs.poll-delay-ms:100}")
    void poll() {
        processNext();
    }

    boolean processNext() {
        TriageWorkItem item = queue.poll();
        if (item == null) {
            return false;
        }

        store.markProcessing(item.jobId());
        try {
            TriageResult result = triageService.triage(item.ticket());
            store.markSucceeded(item.jobId(), result);
        } catch (TicketTriageException exception) {
            store.markFailed(item.jobId(), INVALID_AI_RESPONSE);
        } catch (AiException exception) {
            store.markFailed(item.jobId(), AI_PROVIDER_UNAVAILABLE);
        } catch (RuntimeException exception) {
            // Unexpected details are deliberately excluded from queryable job state.
            store.markFailed(item.jobId(), TRIAGE_FAILED);
        }
        return true;
    }
}
