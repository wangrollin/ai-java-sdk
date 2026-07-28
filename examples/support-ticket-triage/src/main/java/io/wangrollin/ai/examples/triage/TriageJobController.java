package io.wangrollin.ai.examples.triage;

import io.wangrollin.ai.examples.triage.job.TriageJobOperations;
import io.wangrollin.ai.examples.triage.job.TriageJobSnapshot;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Objects;

/**
 * Asynchronous HTTP boundary that submits work quickly and lets callers poll a
 * payload-safe status resource instead of holding a connection open during the
 * provider request.
 */
@RestController
@RequestMapping("/support-tickets/triage-jobs")
public class TriageJobController {
    private final TriageJobOperations coordinator;

    public TriageJobController(TriageJobOperations coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator must not be null");
    }

    @PostMapping
    public ResponseEntity<TriageJobResponse> submit(@RequestBody SupportTicket ticket) {
        TriageJobSnapshot snapshot = coordinator.submit(ticket);
        URI location = URI.create("/support-tickets/triage-jobs/" + snapshot.jobId());
        return ResponseEntity.accepted()
                .location(location)
                .body(TriageJobResponse.from(snapshot));
    }

    @GetMapping("/{jobId}")
    public TriageJobResponse get(@PathVariable("jobId") String jobId) {
        return TriageJobResponse.from(coordinator.get(jobId));
    }
}
