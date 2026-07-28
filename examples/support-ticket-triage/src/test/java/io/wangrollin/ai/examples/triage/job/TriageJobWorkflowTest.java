package io.wangrollin.ai.examples.triage.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.examples.triage.SupportTicket;
import io.wangrollin.ai.examples.triage.SupportTicketTriageService;
import io.wangrollin.ai.examples.triage.TriageResult;
import io.wangrollin.ai.testing.FakeAiClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class TriageJobWorkflowTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void processesQueuedTicketAndPublishesStructuredResult() {
        FakeAiClient fakeClient = FakeAiClient.builder()
                .chatResponse("""
                        {
                          "category": "billing",
                          "priority": "high",
                          "summary": "Enterprise customer cannot download invoices.",
                          "queue": "billing-operations"
                        }
                        """)
                .build();
        Workflow workflow = workflow(2, fakeClient);

        TriageJobSnapshot queued = workflow.coordinator().submit(ticket("ticket-123"));

        assertThat(queued.status()).isEqualTo(TriageJobStatus.QUEUED);
        assertThat(workflow.worker().processNext()).isTrue();
        assertThat(workflow.coordinator().get(queued.jobId()))
                .isEqualTo(new TriageJobSnapshot(
                        queued.jobId(),
                        TriageJobStatus.SUCCEEDED,
                        new TriageResult(
                                "billing",
                                "high",
                                "Enterprise customer cannot download invoices.",
                                "billing-operations"),
                        null));

        ChatRequest request = fakeClient.requests().get(0);
        assertThat(request.messages().get(1).content()).contains("ticket-123");
        assertThat(workflow.worker().processNext()).isFalse();
    }

    @Test
    void recordsSafeProviderFailureWithoutExceptionDetails() {
        FakeAiClient fakeClient = FakeAiClient.builder()
                .chatFailure(new AiException("provider timeout with private routing detail"))
                .build();
        Workflow workflow = workflow(1, fakeClient);
        TriageJobSnapshot queued = workflow.coordinator().submit(ticket("ticket-provider-failure"));

        workflow.worker().processNext();

        TriageJobSnapshot failed = workflow.coordinator().get(queued.jobId());
        assertThat(failed.status()).isEqualTo(TriageJobStatus.FAILED);
        assertThat(failed.errorCode()).isEqualTo(TriageJobWorker.AI_PROVIDER_UNAVAILABLE);
        assertThat(failed.toString()).doesNotContain("private routing detail");
    }

    @Test
    void recordsInvalidStructuredOutputAsSafeFailure() {
        FakeAiClient fakeClient = FakeAiClient.builder()
                .chatResponse("model-output-that-must-not-be-retained")
                .build();
        Workflow workflow = workflow(1, fakeClient);
        TriageJobSnapshot queued = workflow.coordinator().submit(ticket("ticket-invalid-output"));

        workflow.worker().processNext();

        TriageJobSnapshot failed = workflow.coordinator().get(queued.jobId());
        assertThat(failed.errorCode()).isEqualTo(TriageJobWorker.INVALID_AI_RESPONSE);
        assertThat(failed.toString()).doesNotContain("model-output-that-must-not-be-retained");
    }

    @Test
    void rejectsSubmissionWhenAllCapacityIsActive() {
        Workflow workflow = workflow(1, FakeAiClient.builder().chatResponse("unused").build());
        workflow.coordinator().submit(ticket("ticket-active"));

        assertThatExceptionOfType(TriageQueueFullException.class)
                .isThrownBy(() -> workflow.coordinator().submit(ticket("ticket-rejected")));
    }

    @Test
    void evictsOldestTerminalJobToKeepStateBounded() {
        FakeAiClient fakeClient = FakeAiClient.builder()
                .chatResponse("""
                        {
                          "category": "account",
                          "priority": "low",
                          "summary": "Password reset requested.",
                          "queue": "customer-success"
                        }
                        """)
                .build();
        Workflow workflow = workflow(1, fakeClient);
        TriageJobSnapshot first = workflow.coordinator().submit(ticket("ticket-first"));
        workflow.worker().processNext();

        TriageJobSnapshot second = workflow.coordinator().submit(ticket("ticket-second"));

        assertThatExceptionOfType(TriageJobNotFoundException.class)
                .isThrownBy(() -> workflow.coordinator().get(first.jobId()));
        assertThat(workflow.coordinator().get(second.jobId()).status()).isEqualTo(TriageJobStatus.QUEUED);
    }

    private Workflow workflow(int capacity, FakeAiClient fakeClient) {
        TriageJobQueue queue = new InMemoryTriageJobQueue(capacity);
        InMemoryTriageJobStore store = new InMemoryTriageJobStore(capacity);
        TriageJobCoordinator coordinator = new TriageJobCoordinator(queue, store);
        TriageJobWorker worker = new TriageJobWorker(
                queue,
                store,
                new SupportTicketTriageService(fakeClient, objectMapper));
        return new Workflow(coordinator, worker);
    }

    private static SupportTicket ticket(String id) {
        return new SupportTicket(
                id,
                "Invoice export is failing",
                "The invoice export endpoint returns 500 for every admin user.",
                "enterprise");
    }

    private record Workflow(TriageJobCoordinator coordinator, TriageJobWorker worker) {
    }
}
