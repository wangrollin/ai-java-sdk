# Roadmap

This roadmap describes direction, not a fixed delivery schedule. Keep it focused on milestone intent so future AI coding agents can choose small, verifiable next steps without losing the long-term path.

## M1 - v0.1.0 Foundation

Status: completed

Outcome:

- Minimal synchronous chat API.
- Streaming API for incremental model output.
- Typed request and response objects.
- Consistent provider error handling.
- Configurable base URL, API key, model, timeout, and retry behavior.
- Test utilities for mocking model responses in application tests.

## M2 - Production Java Backend Adoption

Status: completed (2026-07-16)

Intent:

- Make the SDK's value clear to Java and Spring Boot backend teams within a short README scan.
- Prove that the SDK helps teams ship AI features with safe observability, tests, and provider
  configuration instead of only wrapping HTTP APIs.
- Keep production reliability and provider boundaries strong while prioritizing adoption evidence.

Focus areas:

- A complete Spring Boot backend workflow demo, starting with a support-ticket triage service.
- Testing guidance and fake-client capabilities for prompt assembly, structured output, failures,
  tool calls, and streaming behavior.
- Optional metrics, tracing, and redacted diagnostics that preserve conservative defaults.
- Provider compatibility evidence for OpenAI-compatible chat, streaming, tool calling, JSON output,
  and Responses API behavior.
- Adoption readiness work such as README messaging, migration notes, release notes, and preserving
  the documented Java 17 baseline through normal CI verification.

Outcome:

- README leads with safe Java backend adoption and a Spring Boot quick path.
- The compiled `support-ticket-triage` workflow demonstrates structured output, safe telemetry,
  externalized configuration, an HTTP boundary, and `FakeAiClient` tests.
- Testing, diagnostics, metrics, tracing, compatibility, upgrade, and Java-baseline guidance are
  documented and covered by the normal Maven verification path.

## M3 - v0.2.0 Release Readiness

Status: completed (2026-07-17)

Intent:

- Turn the post-v0.1.0 snapshot into a GitHub Release that backend adopters can evaluate with clear
  compatibility boundaries and a migration path.
- Keep live-provider checks opt-in and separate from deterministic release verification.

Focus areas:

- Publish the four reusable SDK modules as main, sources, and javadoc jars on GitHub Releases.
- Promote release metadata, changelog, and upgrade documentation, and remove `-SNAPSHOT` coordinates.
- Run the full reactor verification before tagging `v0.2.0`.

## M4 - v0.3.0 Embeddings, RAG, and Async Adoption

Status: completed (2026-07-31)

Intent:

- Expand the SDK from reliable text generation into the backend primitives needed for basic
  retrieval-augmented generation workflows.
- Keep vector storage and document-ingestion policy application-owned instead of prematurely
  freezing a broad RAG framework API; demonstrate one durable pgvector integration without adding
  a reusable SDK storage abstraction.
- Extend backend adoption evidence with a bounded asynchronous support workflow while keeping
  message brokers and job persistence application-owned.

Focus areas:

- A typed synchronous Embeddings API with batch input, request-level model selection, optional
  dimensions, token usage, safe diagnostics, and OpenAI-compatible transport support.
- `FakeAiClient`, Spring Boot injection, lifecycle telemetry, and optional live compatibility probes
  for embedding calls.
- A compiled Spring Boot example that embeds a synthetic corpus, performs in-memory cosine retrieval,
  and builds a grounded chat request without introducing a vector-store abstraction.
- A separate compiled Spring Boot example that persists the same workflow in PostgreSQL/pgvector,
  with optional real-database integration verification.
- Production retry controls that honor bounded `Retry-After` hints, support opt-in jitter, and emit
  safe retry scheduling telemetry.
- Optional Spring Boot Actuator visibility for a metadata-safe local SDK configuration summary,
  without treating provider reachability as a free or side-effect-free health check.
- A compiled asynchronous support-ticket workflow with `202 Accepted` submission, polling, safe
  failure codes, and a replaceable application queue seam.
- A Spring Boot named-client registry for applications that use separate provider accounts or
  endpoints, while preserving the existing default-client injection contract.
- Strict `FakeAiClient` request expectations and explicit completion verification for deterministic
  application tests without a framework-specific matcher dependency.
- Prepare and verify the `0.3.0-SNAPSHOT` development line before a later GitHub Release.

Completion criteria:

- Core, starter, fake-client, telemetry, compatibility, and example coverage pass the full Java 17
  reactor verification.
- Documentation distinguishes OpenAI-compatible SDK evidence, preset-only providers, and Anthropic's
  intentionally unsupported Embeddings capability.
- Applications using the starter can explicitly expose a safe Actuator summary without leaking
  credentials, endpoint URLs, model names, prompts, outputs, or payloads.
- Applications can select fully independent named clients through an immutable registry without
  dynamic bean registration, implicit configuration inheritance, or automatic routing policy.
- The asynchronous example is bounded and deterministic without presenting its in-memory queue as
  durable production infrastructure or reusable SDK API.
- Application tests can assert requests when calls occur and detect configured fake interactions
  that never happened, while existing history-based tests remain compatible.
- Release preparation can remove `-SNAPSHOT` and publish `v0.3.0` without additional feature work.

## M5 - Per-Call Cancellation and Deadlines

Status: completed (2026-08-01)

Intent:

- Let Java backend request and job owners stop AI work without interrupting arbitrary worker threads.
- Bound one complete logical call across individual HTTP attempts, retry delays, parsing, and lazy
  stream consumption while preserving the existing client-level per-attempt timeout.
- Keep execution controls local and provider-neutral rather than adding them to provider payloads or
  Spring Boot global configuration.

Outcome:

- Chat, Responses, and Embeddings interfaces accept optional `AiCallOptions` while retaining their
  original method signatures and behavior.
- Thread-safe cancellation stops pending HTTP futures and retry waits; total timeouts use the same
  path and expose distinct cancellation and deadline exceptions.
- Chat and Responses streams close their response bodies on cancellation or expiry, emit one safe
  failure signal, and continue to treat ordinary caller close as a normal early stop.
- `FakeAiClient`, compiled usage, and deterministic transport and stream tests cover the new call
  control contract without adding artificial fake latency.
- The feature remains unreleased on the existing repository coordinates as explicitly requested;
  no version, tag, or Release work is part of this milestone.

## M6 - Per-Client Concurrency Limits

Status: completed (2026-08-02)

Intent:

- Let applications bound provider pressure and local resource use per configured client without
  introducing a global scheduler or provider-specific rate-limit policy.
- Count one logical call across queueing, retries, and complete stream consumption while keeping
  queued waits under the M5 cancellation and total-timeout contract.

Outcome:

- `AiClient.Builder.maxConcurrentCalls(...)` enables a fair, optional bulkhead; existing clients
  remain unbounded by default.
- Calls beyond the limit do not reach the provider until a slot is available, and queued cancellation
  or deadline expiry preserves the existing typed failures.
- Chat and Responses streams retain their slot until close, EOF, cancellation, or deadline expiry.
- Spring Boot default and named clients accept independent `max-concurrent-calls` settings.
- The feature remains unreleased on the existing coordinates; no version, tag, or Release is created.

## M7 - Streaming Idle Timeouts

Status: completed (2026-08-03)

Intent:

- Bound a stalled provider stream without requiring every operation to use a short total deadline.
- Measure provider inactivity only while application code is blocked reading, rather than counting
  time spent processing an already delivered delta.
- Reuse the M5 lifetime so timeout races, response cleanup, safe failure events, and M6 concurrency
  permit release keep one consistent terminal path.

Outcome:

- `AiCallOptions.streamIdleTimeout(...)` applies an optional fresh timeout to each Chat and
  Responses provider-body read; omission preserves unlimited read idle time.
- A stalled read closes the response body and raises `AiStreamIdleTimeoutException`, while ordinary
  caller close and time between reads remain unaffected.
- Cancellation, total deadlines, and stream idle timeouts preserve the first terminal reason and
  emit no duplicate stream failure event.
- Focused control and real local HTTP tests cover blocked reads, caller processing gaps, cleanup,
  and safe event emission without changing coordinates or publishing a Release.

## M8 - Logical Call and Queue Telemetry

Status: completed (2026-08-04)

Intent:

- Expose one end-to-end signal for an application-visible SDK call instead of requiring operators
  to reconstruct it from a variable number of HTTP attempt events.
- Make concurrency saturation observable through actual queue wait count and duration without a
  polling API, live gauge, client identifier, or provider-specific routing policy.
- Preserve conservative cardinality and redaction across dependency-free logging and metrics,
  Micrometer, and OpenTelemetry.

Outcome:

- `AiEventListener.callCompleted(...)` emits one `AiCallEvent` for Chat, Responses, and Embeddings,
  covering admission, retries, parsing, and complete returned-stream lifetimes.
- Fixed outcomes distinguish success, ordinary failure, cancellation, total deadline, and stream
  idle timeout without carrying exception messages, models, endpoints, prompts, or outputs.
- Actual concurrency waits expose a boolean and duration; unbounded and immediately admitted calls
  retain zero queue time, and queued calls that expire before transport are still observable.
- Logging, in-memory snapshots, Micrometer timers, and OpenTelemetry terminal spans consume the same
  event contract without adding a Release, version, live gauge, or provider call.

## M9 - Bounded Concurrency Admission

Status: completed (2026-08-05)

Intent:

- Bound both active and waiting logical calls for clients that need deterministic overload shedding.
- Reject a full local queue before provider request construction, without misclassifying local
  saturation as a provider response or transport failure.
- Keep existing unbounded concurrency and unlimited fair waiting behavior as compatibility defaults.

Outcome:

- `AiClient.Builder.maxQueuedCalls(...)` adds an optional non-negative waiting capacity alongside
  `maxConcurrentCalls(...)`; zero provides fail-fast admission.
- Overflow raises `AiConcurrencyRejectedException`, emits no HTTP attempt, and records one
  metadata-safe `CONCURRENCY_REJECTED` logical-call outcome with no artificial queue duration.
- Cancellation, total deadlines, fair admission, retries, parsing, and complete stream lifetimes
  retain the existing single-permit behavior, with waiting capacity returned on every queue exit.
- Default and named Spring Boot clients configure independent `max-queued-calls` values without
  changing coordinates, tags, versions, or Releases.

## M10 - Bounded Buffered Responses

Status: completed (2026-08-06)

Intent:

- Prevent malformed or unexpectedly large JSON success and provider-error responses from consuming
  unbounded heap while the SDK materializes them for parsing or redacted diagnostics.
- Keep successful event streams incremental, while applying the same bound to error bodies read
  before a Chat or Responses stream can be returned.

Outcome:

- Chat, Responses, and Embeddings buffered bodies have a conservative 16 MiB default ceiling that
  applications can adjust per `AiClient` without changing provider payloads.
- Declared oversize bodies are cancelled before delivery; chunked bodies are counted incrementally
  and cancelled as soon as a delivered chunk crosses the limit.
- `AiResponseTooLargeException` exposes only status and byte counts, and retry diagnostics never
  bypass the limit or turn an otherwise valid status retry into extra buffering.
- Default and named Spring Boot clients configure independent `max-buffered-response-bytes` values
  without changing coordinates, tags, versions, or Releases.

## M11 - Bounded Streaming Events

Status: completed (2026-08-07)

Intent:

- Prevent a malformed successful SSE event from causing unbounded line or event allocation before
  provider JSON parsing can reject it.
- Bound individual events without imposing a cumulative byte quota on legitimate long-running
  Chat, Responses, or Anthropic streams.

Outcome:

- A shared incremental SSE reader enforces a configurable 1 MiB default against raw field bytes
  before UTF-8 decoding and resets the count at every event boundary.
- `AiStreamEventTooLargeException` exposes only configured and observed byte counts; overflow closes
  the response body and follows the existing safe stream-failure and logical-call cleanup path.
- Core and Spring Boot default and named clients configure independent `max-stream-event-bytes`
  values without changing coordinates, tags, versions, or Releases.

## M12 - Bounded Request Bodies

Status: completed (2026-08-08)

Intent:

- Prevent unexpectedly large serialized prompts, embedding batches, image data, or tool definitions
  from being copied into the HTTP publisher and uploaded without a client-side boundary.
- Apply one provider-neutral limit to every API without exposing request content in failures or
  normal lifecycle telemetry.

Outcome:

- Chat, Responses, and Embeddings enforce a configurable 16 MiB default against the exact serialized
  UTF-8 request body before transport publication or an HTTP attempt.
- `AiRequestTooLargeException` exposes only configured and observed byte counts; adapter JSON remains
  local and payload diagnostics receive no rejected request.
- Core and Spring Boot default and named clients configure independent `max-request-bytes` values
  without changing coordinates, tags, versions, or Releases.

## M13 - Bounded Retry Budgets

Status: completed (2026-08-09)

Intent:

- Prevent many concurrent transient failures from multiplying provider pressure up to each call's
  independent attempt limit.
- Keep the original provider or transport failure as the caller-visible result when local retry
  capacity is unavailable, without adding another queue or timer.

Outcome:

- `RetryPolicy.Builder.retryBudgetCapacity(...)` optionally creates a per-client token budget;
  omission preserves the existing unlimited behavior and zero suppresses all retries.
- Each scheduled status or transport retry consumes one token, while every 2xx response restores one
  token up to capacity so isolated transient failures do not permanently disable retry recovery.
- Concurrent calls share one atomic budget, abandoned retry scheduling returns its reservation, and
  exhaustion creates no retry-scheduled event, delay, discarded response body, or extra HTTP attempt.
- Spring Boot default and named clients configure and own independent `retry.budget-capacity` values
  without changing coordinates, tags, versions, or Releases.

## M14 - Retry Budget Exhaustion Telemetry

Status: completed (2026-08-10)

Intent:

- Let operators distinguish retry-budget pressure from ordinary attempt-limit exhaustion without
  exposing mutable token state or adding a polling API.
- Keep exhaustion signals safe to aggregate across default and named clients that share a listener.

Outcome:

- Retryable status and transport failures emit one `AiRetryBudgetExhaustedEvent` only when the
  configured budget denies another attempt; normal attempt limits and unlimited budgets do not.
- The event contains only operation, stream flag, failed attempt, and optional status code, omitting
  client names, models, endpoints, configured capacity, remaining tokens, and provider content.
- Safe logging, in-memory snapshots, Micrometer counters, and OpenTelemetry spans expose the same
  instantaneous signal without a live gauge, coordinate change, version, tag, or Release.

## M15 - Per-Client Circuit Breakers

Status: completed (2026-08-11)

Intent:

- Suppress first attempts during sustained provider outages without changing default client behavior.
- Count one terminal transport outcome after retries rather than opening on individual attempts.
- Allow bounded recovery probing without a scheduler, polling API, or application-wide shared state.

Outcome:

- `AiClient.Builder.circuitBreakerPolicy(...)` optionally opens after consecutive configured HTTP
  statuses or transport failures; omission keeps every logical call eligible for transport.
- Open circuits reject with `AiCircuitOpenException` and `CIRCUIT_OPEN` before request serialization,
  payload diagnostics, or an HTTP attempt; admission is revalidated after local concurrency waits.
- A monotonic cooldown admits exactly one half-open probe. Its qualifying failure restarts cooldown,
  another provider response closes the circuit, and local control or parsing failures remain neutral.
- Spring Boot default and named clients own independent policies and runtime state without coordinate,
  version, tag, or Release changes.

## M16 - Bounded Generated Output

Status: completed (2026-08-12)

Intent:

- Bound cumulative successful Chat and Responses output in addition to raw provider response bodies.
- Protect long-running streams from unbounded application-visible text or tool-argument growth while
  keeping legitimate multi-event streams incremental.
- Preserve content-safe failure reporting and independent per-client configuration.

Outcome:

- `AiClient.Builder.maxOutputBytes(...)` applies a 16 MiB default to generated text and tool-call
  argument bytes for synchronous Chat and Responses results.
- Chat and Responses streams count returned deltas cumulatively across SSE events and fail with
  `AiOutputTooLargeException` through the existing stream cleanup and telemetry path.
- The typed exception exposes only configured and observed byte counts, never generated content.
- Spring Boot default and named clients bind independent `max-output-bytes` settings without
  coordinate, version, tag, or Release changes.

## M17 - Circuit Breaker Transition Telemetry

Status: completed (2026-08-13)

Intent:

- Make circuit opening and recovery observable without exposing a racy live-state API.
- Preserve bounded cardinality and safe aggregation when default and named clients share a listener.
- Distinguish probe success, failure, and local abandonment without treating local failures as
  provider recovery results.

Outcome:

- `AiEventListener.circuitBreakerStateChanged(...)` emits enum-only transitions among `CLOSED`,
  `OPEN`, and `HALF_OPEN`, with a bounded reason for threshold, probe, and abandonment paths.
- Events omit client names, operations, models, endpoints, policies, statuses, exceptions, and
  provider content; disabled breakers emit no transition signal.
- Logging, in-memory snapshots, Micrometer counters, and OpenTelemetry spans consume the same
  historical event without adding a live gauge, coordinate, version, tag, or Release.

## Later Candidate Milestones

### Spring Boot Production Integration

Deepen Spring Boot integration around configuration, dependency injection, actuator-style visibility,
and application-level examples. The goal is to make a backend service demo feel like the natural
first adoption path.

### AI Testing Toolkit

Turn the in-memory fake into a stronger testing story for AI-integrated Java services. Candidate
areas include request assertions, scripted failures, structured output fixtures, tool-call fixtures,
streaming edge cases, and prompt regression examples.

### Provider Compatibility and Routing

Add provider modules, presets, fallback, or routing only when they provide real user value beyond the
existing OpenAI-compatible path. Compatibility matrices and tests should come before broad support
claims.

### Production Control Plane

Continue hardening timeout, cancellation, concurrency, retry, streaming, error classification,
metrics, tracing, redaction, and release verification so production behavior remains the project's
main advantage.
