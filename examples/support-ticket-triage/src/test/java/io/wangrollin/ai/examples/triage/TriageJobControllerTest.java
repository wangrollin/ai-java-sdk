package io.wangrollin.ai.examples.triage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.wangrollin.ai.examples.triage.job.TriageJobNotFoundException;
import io.wangrollin.ai.examples.triage.job.TriageJobOperations;
import io.wangrollin.ai.examples.triage.job.TriageJobSnapshot;
import io.wangrollin.ai.examples.triage.job.TriageJobStatus;
import io.wangrollin.ai.examples.triage.job.TriageQueueFullException;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TriageJobControllerTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void submitsJobAndReturnsPollingLocation() throws Exception {
        StubCoordinator coordinator = new StubCoordinator();
        MockMvc mvc = mvc(coordinator);

        MvcResult response = mvc.perform(post("/support-tickets/triage-jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ticket())))
                .andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();

        assertThat(response.getResponse().getHeader("Location"))
                .isEqualTo("/support-tickets/triage-jobs/job-123");
        JsonNode body = objectMapper.readTree(response.getResponse().getContentAsString());
        assertThat(body.get("jobId").asText()).isEqualTo("job-123");
        assertThat(body.get("status").asText()).isEqualTo("queued");
        assertThat(coordinator.submittedTicket).isEqualTo(ticket());
    }

    @Test
    void returnsCompletedJobResult() throws Exception {
        StubCoordinator coordinator = new StubCoordinator();
        coordinator.snapshot = new TriageJobSnapshot(
                "job-123",
                TriageJobStatus.SUCCEEDED,
                new TriageResult("billing", "high", "Invoice export is unavailable.", "billing-operations"),
                null);

        MvcResult response = mvc(coordinator).perform(get("/support-tickets/triage-jobs/job-123"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();

        JsonNode body = objectMapper.readTree(response.getResponse().getContentAsString());
        assertThat(body.get("status").asText()).isEqualTo("succeeded");
        assertThat(body.get("result").get("queue").asText()).isEqualTo("billing-operations");
    }

    @Test
    void mapsQueueCapacityAndUnknownJobsToStableErrors() throws Exception {
        StubCoordinator fullCoordinator = new StubCoordinator();
        fullCoordinator.submitFailure = new TriageQueueFullException();

        MvcResult fullResponse = mvc(fullCoordinator).perform(post("/support-tickets/triage-jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ticket())))
                .andExpect(status().isServiceUnavailable())
                .andReturn();
        assertThat(objectMapper.readTree(fullResponse.getResponse().getContentAsString()).get("error").asText())
                .isEqualTo("triage_queue_full");

        StubCoordinator missingCoordinator = new StubCoordinator();
        missingCoordinator.getFailure = new TriageJobNotFoundException();

        MvcResult missingResponse = mvc(missingCoordinator)
                .perform(get("/support-tickets/triage-jobs/missing"))
                .andExpect(status().isNotFound())
                .andReturn();
        assertThat(objectMapper.readTree(missingResponse.getResponse().getContentAsString()).get("error").asText())
                .isEqualTo("triage_job_not_found");
    }

    private MockMvc mvc(TriageJobOperations coordinator) {
        return MockMvcBuilders
                .standaloneSetup(new TriageJobController(coordinator))
                .setControllerAdvice(new TriageHttpExceptionHandler())
                .build();
    }

    private static SupportTicket ticket() {
        return new SupportTicket(
                "ticket-123",
                "Invoice export is failing",
                "The invoice export endpoint returns 500 for every admin user.",
                "enterprise");
    }

    private static final class StubCoordinator implements TriageJobOperations {
        private TriageJobSnapshot snapshot = new TriageJobSnapshot(
                "job-123", TriageJobStatus.QUEUED, null, null);
        private SupportTicket submittedTicket;
        private RuntimeException submitFailure;
        private RuntimeException getFailure;

        @Override
        public TriageJobSnapshot submit(SupportTicket ticket) {
            if (submitFailure != null) {
                throw submitFailure;
            }
            submittedTicket = ticket;
            return snapshot;
        }

        @Override
        public TriageJobSnapshot get(String jobId) {
            if (getFailure != null) {
                throw getFailure;
            }
            return snapshot;
        }
    }
}
