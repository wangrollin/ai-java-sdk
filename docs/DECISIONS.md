# Decisions

This file records durable project decisions that future AI coding agents should preserve unless new project facts justify changing them. Keep entries short, date them, and prefer updating this file when a change introduces an important tradeoff.

## 2026-07-11 - Build a Java-First Production SDK

Decision: `ai-java-sdk` should remain a Java-first, production-oriented SDK rather than a thin HTTP wrapper around model provider APIs.

Context:

- Java backend teams need typed APIs, predictable resource behavior, test support, and operational hooks.
- Calling a model API once is easy; operating it safely in production requires SDK-level structure.

Implications:

- Public APIs should use clear Java types instead of raw maps when the behavior is stable enough to model.
- Reliability, diagnostics, streaming behavior, retries, and testing utilities are core SDK concerns.
- Provider-specific JSON should stay inside adapters unless exposing it is a deliberate compatibility decision.

## 2026-07-11 - Keep OpenAI-Compatible Support as the Default Provider Path

Decision: OpenAI-compatible APIs remain the default implementation path while provider-specific modules are added only through focused adapter boundaries.

Context:

- The current SDK already supports OpenAI-compatible chat completions and Responses API usage.
- Many model services expose OpenAI-compatible protocols, so this path gives broad value without multiplying public APIs too early.

Implications:

- New provider work should first check whether a provider preset is enough.
- Provider-specific capabilities should not reshape common public APIs unless the behavior is broadly useful and stable.
- Adapter tests should protect the provider boundary from accidental wire-format leakage.

## 2026-07-13 - Separate Provider Presets from Compatibility Claims

Decision: Provider presets are configuration shortcuts and must not be treated as live-provider
compatibility promises without recorded evidence.

Context:

- The SDK exposes presets for several OpenAI-compatible services, but local tests mostly verify the
  shared OpenAI-compatible adapter rather than every live provider and model combination.
- Java backend adopters need to know whether a capability is SDK-verified, live-provider verified,
  preset-only, unsupported, or still unknown before relying on it in production.

Implications:

- `docs/COMPATIBILITY.md` is the source of truth for provider capability evidence.
- New presets should update the compatibility matrix in the same change.
- Live-provider verification should record capabilities and limitations without committing secrets,
  API keys, prompts, model outputs, or raw provider payloads.

## 2026-07-12 - Add Claude Through the Internal Adapter Boundary

Decision: Anthropic Claude support is implemented as a native Messages API adapter behind the existing internal provider boundary.

Context:

- Claude Messages differs from OpenAI Chat Completions and Responses in authentication headers, system-message placement, content blocks, tool-use blocks, and named streaming events.
- The public chat API can represent Claude's basic text, streaming text, and function-tool workflow without adding a second public client shape.
- Claude Messages is not an OpenAI Responses API equivalent, so mapping Responses calls to Claude would create misleading compatibility claims.

Implications:

- `AiChatClient` remains the common surface for OpenAI-compatible chat and Claude Messages.
- `AiResponseClient` stays OpenAI-compatible only unless a provider exposes the Responses API protocol.
- Provider adapters own protocol-specific headers, endpoint paths, JSON payloads, and stream event parsing.

## 2026-07-12 - Use a Neutral Internal Turn Protocol

Decision: Provider adapters should translate through an internal typed content block, tool-call, and
stream-event protocol instead of binding SDK internals to Chat Completions, OpenAI Responses, or
Claude Messages directly.

Context:

- The SDK now supports multiple provider wire shapes with overlapping but different concepts:
  chat messages, Responses typed input items, Claude content blocks, function tools, tool results,
  and named streaming events.
- Public `chat` and `response` APIs remain useful compatibility facades, but using either one as
  the adapter SPI would make the other protocols look like second-class translations.

Implications:

- Public API requests should map into the neutral internal protocol before provider serialization.
- Provider-specific wire details should remain in focused adapters for chat completions, Responses,
  and Claude Messages.
- New provider work should extend the neutral protocol only for stable SDK concepts, not for raw
  provider JSON escape hatches by default.

## 2026-07-11 - Observability Must Be Conservative by Default

Decision: Default lifecycle events, metrics, tracing, and diagnostics must not expose API keys, prompts, model outputs, tool arguments, or raw provider response bodies.

Context:

- AI payloads often contain private user data, business data, or credentials.
- Production SDK users need diagnostics, but the safest default is metadata-only observability.

Implications:

- New telemetry fields must be reviewed for sensitive content before they are added.
- Raw payload diagnostics should remain opt-in and redaction-aware.
- Examples should avoid encouraging unsafe logging patterns.

## 2026-07-11 - Preserve AI Coding Continuity

Decision: Each significant AI coding iteration should update the project state, and important tradeoffs should be recorded here.

Context:

- The project is intended to develop through repeated pure AI coding sessions.
- Without an explicit state handoff, future sessions can waste effort reconstructing current goals or over-optimize local details.

Implications:

- `docs/PROJECT_STATE.md` is the source of truth for the active milestone, risks, and next candidates.
- `docs/ROADMAP.md` holds longer-term direction without becoming a detailed task tracker.
- If a future change makes the current milestone less useful, record the reason and update the milestone rather than continuing by inertia.

## 2026-07-11 - Focus on Java Backend Adoption

Decision: The recommended project position is a production-ready Java and Spring Boot backend AI
integration SDK, not a general agent framework, not an official SDK replacement, and not a race to
list the most providers.

Context:

- The current codebase is strongest around backend integration concerns: safe lifecycle events,
  redacted diagnostics, Micrometer metrics, OpenTelemetry tracing, Spring Boot auto-configuration,
  retries, streaming behavior, provider presets, and in-memory testing.
- Java backend teams are more likely to adopt the project because it reduces production integration
  work than because it exposes every model-provider feature first.
- Provider support has adoption value only when backed by compatibility evidence and stable public
  APIs.

Implications:

- README messaging should lead with safe Java backend adoption, Spring Boot readiness, testability,
  and OpenAI-compatible provider switching.
- Near-term milestones should prioritize a realistic Spring Boot workflow demo, fake-client testing
  guidance, observability examples, and provider compatibility matrices.
- New provider work should avoid broad support claims until chat, streaming, tool calling, JSON
  output, and Responses API behavior are verified.
- Agent runtime abstractions, broad orchestration, and speculative provider-specific public APIs are
  out of scope unless future user evidence justifies them.

## 2026-07-14 - Use Java 17 as the Minimum Runtime Baseline

Decision: Published SDK artifacts target Java 17, and CI verifies the project on both Java 17 and a
current JDK.

Context:

- Requiring Java 25 excluded established Java and Spring Boot environments without providing an
  SDK capability that depended on Java 25.
- The current Spring Boot, JUnit, Micrometer, OpenTelemetry, and Jackson dependencies support Java
  17, and the SDK's language features are available in Java 17.
- The only production source incompatibility was a convenience collection method introduced after
  Java 17, so lowering the baseline did not require changing the public API or runtime behavior.

Implications:

- Production code, tests, and examples must avoid JDK APIs introduced after Java 17 unless the
  minimum baseline is deliberately reconsidered.
- Maven compiles with `--release 17`, and the build environment accepts JDK 17 or newer.
- CI runs the complete verification path on Java 17 to protect the minimum baseline and on a current
  JDK to detect forward-compatibility problems.

## 2026-07-14 - Keep Live Provider Verification Explicit and Credential-Free by Default

Decision: Live-provider compatibility probes must be explicitly selected and configured through the
runtime environment; they are not part of the default Maven verification or CI workflow.

Context:

- Real-provider calls require private credentials, may incur cost, and can become nondeterministic as
  provider models and APIs change.
- Local adapter tests prove SDK wire behavior but cannot establish that every preset and model accepts
  the same capabilities in production.
- Compatibility evidence is useful only when it can be reproduced without storing prompts, outputs,
  credentials, or raw provider payloads.

Implications:

- `LiveProviderCompatibilityIT` is run by name and fails before sending requests when required runtime
  configuration is missing or invalid.
- The probe uses synthetic inputs, a bounded timeout, no retries, and metadata-only result output.
- A capability is marked `Live verified` only after a successful run is recorded with date, preset,
  model, tested capabilities, and limitations.
- Default CI remains deterministic and never depends on provider credentials or availability.

## 2026-07-15 - Use the Next Snapshot Version on Main Between Releases

Decision: After a release is tagged, ongoing development on `main` uses the next planned semantic
version with a `-SNAPSHOT` suffix until release preparation removes the suffix.

Context:

- The `v0.1.0` tag contains the initial core and Spring Boot foundation, while later work added new
  modules and provider capabilities without changing the Maven version from `0.1.0`.
- Reusing a released coordinate for unreleased source can overwrite local Maven artifacts and makes
  README dependency examples look available when the tagged release does not contain them.
- The current post-`0.1.0` changes include additive capabilities and one documented configuration
  migration, so `0.2.0-SNAPSHOT` is the appropriate pre-1.0 development line.

Implications:

- Parent and child POM versions must remain aligned on the same snapshot version during development.
- README and upgrade documentation must distinguish the latest tagged release from capabilities on
  `main`.
- Release preparation should finalize the changelog, remove `-SNAPSHOT`, verify the reactor, and tag
  the exact released commit before the next development version is chosen.

## 2026-07-16 - Close M2 on Repository-Verifiable Criteria

Decision: Close M2 when its documented completion criteria are satisfied by repository evidence and
deterministic verification; do not make an external, credential-dependent live-provider call an
implicit milestone gate.

Context:

- The M2 README, Spring Boot example, testing guidance, observability examples, compatibility matrix,
  and Java 17 baseline criteria are all present and verified by `mvn verify`.
- Live-provider verification requires private credentials, incurs external variability, and is
  already explicitly modeled as an opt-in workflow.

Implications:

- M2 is completed on 2026-07-16, with its audit evidence recorded in `docs/PROJECT_STATE.md`.
- The first non-OpenAI live evidence and stable `0.2.0` preparation initially formed M3 - Release
  Readiness; the 2026-07-17 decision below narrows the release gate to deterministic GitHub Release
  preparation.
- Compatibility claims remain unchanged until a live probe succeeds and its metadata-only evidence
  is recorded.

## 2026-07-17 - Publish v0.2.0 Through GitHub Releases Only

Decision: Publish `v0.2.0` as a GitHub Release containing the main, sources, and javadoc jars for the
four reusable SDK modules. Do not make Maven Central setup or live non-OpenAI verification release
gates.

Context:

- The project currently distributes releases through GitHub and does not have Maven Central signing,
  staging, or deployment configuration.
- Live-provider calls require credentials and external coordination, while the compatibility matrix
  already distinguishes locally verified behavior from live-provider evidence.
- The support-ticket triage module is a compiled source example rather than a reusable dependency.

Implications:

- Release assets include core, Spring Boot starter, Micrometer, and OpenTelemetry jars; the example
  module is verified by the reactor but is not uploaded.
- Users install the tagged source locally for normal Maven resolution or manage downloaded jars and
  transitive dependencies directly.
- Live-provider verification remains optional and does not expand compatibility claims until safe,
  model-specific evidence is recorded.

## 2026-07-17 - Make Embeddings the M4 Capability Boundary

Decision: M4 adds a typed OpenAI-compatible Embeddings API, an in-memory RAG example, and a separate
application-owned PostgreSQL/pgvector example, but does not add a public vector-store,
document-ingestion, chunking, or agent-runtime abstraction.

Context:

- Chat, Responses, structured-output, tool-call, and image-input plumbing already cover the main
  generation path, while retrieval workflows still lack a basic vector-generation primitive.
- Vector storage and ingestion policy vary substantially across applications and databases; adding
  those abstractions without usage evidence would freeze speculative public APIs. A concrete
  pgvector example provides adoption evidence without making its storage seam reusable SDK API.
- Generation and embedding models are normally different, so the example uses request-level model
  overrides while the starter keeps its existing single default-model contract.

Implications:

- `AiEmbeddingClient` is synchronous and batch-oriented; streaming embeddings are out of scope.
- OpenAI-compatible providers receive `/embeddings` requests, while Anthropic fails explicitly as
  unsupported instead of silently routing to another service.
- Both RAG examples own synthetic documents, retrieval, and prompt assembly. The pgvector example
  owns its schema and JDBC implementation without presenting it as production infrastructure for
  every application.
- M4 remains on GitHub Release distribution; Maven Central is deferred rather than made a feature gate.

## 2026-07-24 - Support a Separate Default Embedding Model

Decision: Allow `AiClient` and the Spring Boot starter to configure a default Embedding model that
is independent from the generation default. When it is omitted, Embedding requests fall back to the
existing default model.

Context:

- Generation and Embedding APIs normally use different provider models, so repeating a model on
  every Embedding request pushes deployment configuration into application workflow code.
- A second client would duplicate endpoint, authentication, retry, timeout, and observability
  configuration when both model families use the same provider account.
- Existing applications rely on `defaultModel` for all model-backed operations and must remain
  source- and behavior-compatible.

Implications:

- Model precedence is request-level model, dedicated Embedding default, then generation default.
- Spring Boot exposes optional `ai.sdk.embedding-model`; a configured blank value fails fast, while
  an omitted value falls back to `ai.sdk.model`.
- Provider, base URL, API key, timeout, retry, and telemetry remain shared by one client. Separate
  provider accounts or endpoints still require separate client instances.

## 2026-07-27 - Keep Actuator Visibility Local, Minimal, and Explicit

Decision: Provide a dedicated, read-only `aisdk` Actuator endpoint for the client auto-configured by
the Spring Boot starter. Report only SDK version, provider protocol, preset, local adapter
capabilities, and retry enablement; do not perform remote health probes or expose models, endpoint
URLs, timeouts, credentials, prompts, outputs, or provider payloads.

Context:

- Backend teams need a quick way to confirm which SDK protocol and operational controls are active
  without enabling payload diagnostics or inspecting application internals.
- A provider request used as a health check can incur cost, consume rate limits, expose data, and
  create false outages when model services are intentionally isolated from management traffic.
- Provider presets are configuration shortcuts rather than live compatibility evidence, so an
  operational endpoint must not imply that every advertised adapter capability was verified against
  the configured provider and model.

Implications:

- Applications must add Spring Boot Actuator and explicitly expose `aisdk`; the starter keeps the
  Actuator dependency optional.
- The endpoint describes SDK adapter capability rather than remote provider availability, and its
  documentation points users to the compatibility evidence matrix.
- Applications that need live readiness checks own probe inputs, frequency, timeout, cost, and
  failure policy instead of inheriting a hidden SDK network call.
- Custom application-provided clients continue to disable the starter-managed endpoint because the
  starter cannot safely infer their effective configuration.

## 2026-07-28 - Keep Asynchronous Workflow Infrastructure Application-Owned

Decision: Extend the support-ticket example with an asynchronous job API and a bounded in-memory
queue adapter, but do not add messaging, job persistence, or background-work abstractions to the SDK.

Context:

- Backend teams often invoke AI from queue consumers or jobs instead of holding an HTTP request open.
- Choosing Kafka, RabbitMQ, delivery guarantees, retention, and idempotency policy is an application
  architecture decision rather than a provider-client concern.
- A bounded process-local adapter keeps the example compiled and deterministic while making the
  replacement boundary explicit.

Implications:

- The synchronous triage endpoint remains compatible; asynchronous submission returns `202` and a
  polling resource with queued, processing, succeeded, or failed state.
- Job failures retain only stable application error codes, never exception messages, prompts, model
  output, or provider payloads.
- Production applications replace both the queue and job store and own persistence, redelivery,
  idempotency, retention, and dead-letter behavior.
- M4 includes this adoption evidence before stable `v0.3.0` release preparation resumes.

## 2026-07-29 - Add Explicit, Independent Spring Boot Named Clients

Decision: Extend the Spring Boot starter with an immutable `AiClientRegistry` containing the
existing default client and fully independent named clients. Do not dynamically register arbitrary
qualified beans, inherit default provider settings, or add automatic routing and fallback policy.

Context:

- Generation and Embeddings traffic can require different provider accounts, endpoints, credentials,
  timeouts, or retry policies even when application services use the same SDK.
- The existing starter intentionally creates one default client implementing all three narrow
  interfaces, and applications depend on that injection behavior remaining source-compatible.
- Dynamic bean registration and partial configuration inheritance introduce ambiguous override,
  collision, and accidental-routing behavior that is unnecessary for the first multi-client use case.

Implications:

- Root-level `ai.sdk.*` continues to configure the default client, registered under the stable name
  `default`; additional clients use fully specified `ai.sdk.clients.<name>.*` entries.
- Applications select a named client at their own configuration boundary and can expose the narrow
  interface needed by business services.
- All starter-managed clients share optional HTTP, telemetry, diagnostics, and redaction beans.
  Lifecycle events remain aggregated and do not add a client-name metrics or tracing dimension.
- Actuator exposes only provider protocol, preset, local capabilities, and retry enablement for named
  clients; credentials, endpoints, models, timeouts, prompts, outputs, and payloads remain hidden.
- This feature is included in `0.3.0-SNAPSHOT` before stable release preparation rather than skipping
  the planned `v0.3.0` release line.

## 2026-07-30 - Use Standard Assertion Callbacks for Strict Fake Interactions

Decision: Extend `FakeAiClient` outcome methods with optional `Consumer<Request>` assertions and add
an explicit `verifyComplete()` check. Do not add a framework-specific matcher DSL, require request
value equality, or make strict completion verification automatic.

Context:

- Existing request histories support post-call inspection but do not identify an incorrect request
  at the interaction where it occurred or detect configured outcomes that were never consumed.
- JUnit, AssertJ, and other Java test libraries already provide expressive assertions and useful
  failure messages; duplicating that behavior in an SDK matcher hierarchy would expand the public
  API without improving provider behavior.
- Request classes intentionally expose immutable fields but do not define whole-object value
  equality, so exact object matching would introduce a separate compatibility decision.

Implications:

- A configured request assertion runs after history recording and before the matching result or
  failure, including stream-opening and malformed-stream outcomes.
- Assertion failures propagate unchanged, and `verifyComplete()` reports nonzero remaining outcome
  counts with `AssertionError`.
- Existing builder methods, request histories, missing-outcome errors, and non-strict tests remain
  source- and behavior-compatible.
- The feature remains independent of JUnit and AssertJ and is included in `v0.3.0` as the final M4
  testing-experience enhancement before release preparation.

## 2026-07-31 - Close M4 with the v0.3.0 GitHub Release

Decision: Publish the completed M4 work as `v0.3.0` through the existing GitHub Release channel
before beginning the next product capability on a `0.4.0-SNAPSHOT` development line.

Context:

- Embeddings, both RAG examples, smart retry scheduling, safe Actuator visibility, asynchronous
  workflow evidence, named clients, and strict fake interactions are complete and deterministic.
- Keeping the release boundary before further public API work gives adopters one stable coordinate
  and keeps cancellation semantics out of an already completed milestone.

Implications:

- The release contains main, sources, and javadoc jars for core, Spring Boot starter, Micrometer,
  and OpenTelemetry; example modules remain source-only verification modules.
- The release commit is tagged exactly as `v0.3.0`, and subsequent work uses `0.4.0-SNAPSHOT`.
- Live-provider compatibility probes remain optional and are not a release gate.

## 2026-08-01 - Keep Cancellation and Deadlines in Per-Call Execution Options

Decision: Add cancellation and an end-to-end timeout through provider-neutral `AiCallOptions`
overloads. Keep the client-level timeout as a per-HTTP-attempt limit, and do not place local
execution controls in provider request objects or Spring Boot global configuration.

Context:

- One synchronous SDK invocation can span request preparation, several HTTP attempts, provider
  retry delays, parsing, and a lazily consumed response stream.
- Interrupting a shared worker thread is too broad for application request-disconnect and job-stop
  signals, while relying only on `HttpRequest.timeout` gives each retry a fresh budget and does not
  bound stream consumption.
- Chat, Responses, and Embeddings already share one transport path, so a common call lifetime can
  enforce the same behavior without leaking provider-specific fields.

Implications:

- `AiCancellationTokenSource` owns idempotent cancellation and passes a read-only token to one or
  more calls; `AiCallCancelledException` and `AiDeadlineExceededException` remain distinguishable
  under the existing `AiException` base type.
- The HTTP executor uses cancellable futures, retry waits observe the same lifetime, and stream
  response bodies remain registered until completion or explicit close.
- Existing interface methods remain source- and binary-compatible. Third-party implementations use
  default overloads that reject non-empty controls until the implementation can honor them.
- Fake outcomes stay immediate and deterministic: pre-cancelled calls do not consume an outcome,
  while the fake does not manufacture latency for total-timeout tests.
- At the user's explicit request, this iteration remains in `Unreleased` on the existing `0.3.0`
  coordinates and does not create a version change, tag, or GitHub Release.

## 2026-08-02 - Bound Complete Logical Calls Per Client

Decision: Add an opt-in fair concurrency limit to each `AiClient`, with unbounded behavior as the
compatibility default. Do not make the limit global or treat it as provider rate limiting.

Context:

- Retries and long-lived streams can consume provider and application capacity beyond the number of
  business operations visible at one HTTP attempt.
- M5 already provides a cancellation- and deadline-aware lifetime that can safely bound queue waits.

Implications:

- One permit covers queue exit, every retry, parsing, and complete stream consumption.
- Queued calls emit no request attempt and retain their typed cancellation or deadline failure.
- Default and named Spring clients configure limits independently; omitted limits stay unbounded.
- Callers must close streams to release both the HTTP body and concurrency capacity promptly.
- This work remains unreleased and does not change coordinates, create a tag, or publish a Release.

## 2026-08-03 - Time Only Active Blocking Stream Reads

Decision: Add an optional per-call stream idle timeout that runs around each blocking provider-body
read. Do not start one continuous timer when a stream is returned, and do not turn it into global
Spring Boot configuration.

Context:

- The client HTTP timeout primarily governs opening an input-stream response, while an opened stream
  can stop delivering bytes without completing.
- A total call timeout bounds that case, but applications may need a generous overall generation
  budget and a much shorter limit for a provider connection that has stopped making progress.
- Counting time between iterator calls would mistake application processing and downstream
  backpressure for provider inactivity.

Implications:

- Every underlying Chat or Responses body read receives a fresh positive idle budget from
  `AiCallOptions`; successful reads disarm it until the caller asks for more data.
- A stalled read uses a distinct `AiStreamIdleTimeoutException` and the existing M5 stop path, so
  response bodies, cancellation registrations, safe failure events, and M6 permits are released.
- Calls without the option retain unlimited stream idle time, fake streams remain immediate, and no
  coordinate, tag, Release, or provider payload changes are introduced.

## 2026-08-04 - Emit One Terminal Event Per Logical Call

Decision: Add one metadata-safe terminal event for each HTTP-backed SDK call and derive queue
saturation from actual wait count and duration. Do not add a live queue gauge, correlation ID,
client name, model, endpoint, or provider payload field.

Context:

- Attempt events deliberately count retries separately and finish when a streaming response opens,
  so they cannot express application-visible end-to-end latency or a stream's retained capacity.
- A live active/queued gauge would require additional polling and identity semantics and can race
  with the fair admission lock, while an observed wait directly answers whether capacity saturated.
- Logical-call telemetry must remain useful for a call that expires before its first HTTP attempt
  and for a stream that ends long after its opening attempt succeeded.

Implications:

- `AiCallEvent` contains only a bounded SDK operation, stream flag, fixed outcome, total duration,
  queued flag, and queue duration; attempt events remain unchanged and available for HTTP analysis.
- A normal return, stream EOF, or caller-controlled early close succeeds. Provider or parsing
  failures, cancellation, total deadlines, and idle timeouts retain bounded terminal categories.
- Micrometer records one logical-call timer and a queue timer only for actual waits; OpenTelemetry
  reconstructs one terminal logical span without model, URL, path, status, or diagnostic text.
- Abandoned streams intentionally remain visible as a resource-management risk rather than being
  reported as completed, and this unreleased work changes no coordinates, tags, or Releases.

## 2026-08-05 - Bound Waiting Calls and Reject Before Transport

Decision: Add an optional waiting-call capacity to the existing per-client fair concurrency limit.
Keep waiting unlimited when omitted, allow zero-capacity fail-fast admission, and represent overflow
with a typed local exception and bounded logical-call outcome rather than a synthetic provider error.

Context:

- Limiting active calls protects provider and socket capacity, but an unlimited number of application
  threads can still wait behind a long-running request or an unclosed stream.
- Total deadlines bound how long one caller waits but do not bound the number of callers consuming
  local thread and request capacity at the same time.
- Applications need a deterministic signal they can map to HTTP overload responses, broker retry,
  or load shedding without issuing another provider request.

Implications:

- `maxQueuedCalls` requires `maxConcurrentCalls`; omission preserves the M6 behavior, zero rejects
  whenever every active slot is occupied, and positive values cap fair waiters.
- Rejected calls create no attempt event and report `AiConcurrencyRejectedException` plus
  `CONCURRENCY_REJECTED`; because they never wait, their logical queue duration remains zero.
- Queue capacity is returned after admission, cancellation, deadline expiry, interruption, or a
  tracking failure, while an acquired permit still spans retries and complete stream consumption.
- Default and named Spring clients remain independent. This is local admission control, not provider
  rate limiting or automatic retry policy, and no coordinate, version, tag, or Release changes.

## 2026-08-06 - Bound Only Responses the SDK Buffers

Decision: Apply a configurable 16 MiB default ceiling to non-streaming JSON bodies and stream-opening
error bodies. Keep successful event streams incremental instead of imposing a total output quota.

Context:

- The JDK string body handler otherwise materializes arbitrary success and error bodies before the
  provider adapter can validate their shape.
- Streaming successes are consumed incrementally, but non-2xx stream responses are buffered so the
  SDK can expose a structured provider error.

Implications:

- A declared oversized body is cancelled before delivery, while chunked delivery is counted and
  cancelled as soon as a delivered chunk crosses the configured limit.
- `AiResponseTooLargeException` contains status and byte counts but no body, prompt, output, model,
  endpoint, or credential data; logical-call telemetry classifies it as an ordinary bounded failure.
- Retry diagnostics may omit an oversized intermediate error payload but still follow the configured
  status retry policy without exceeding the body limit.
- Core and Spring Boot clients can raise or lower the limit independently. This work changes no
  coordinate, tag, version, or Release.

## 2026-08-07 - Bound Raw Bytes Per Streaming Event

Decision: Apply a configurable 1 MiB default ceiling to each successful SSE event before decoding
field data into Java strings. Reset the count at every event boundary instead of limiting the full
stream.

Context:

- Incremental response bodies avoid buffering a whole generation, but `BufferedReader.readLine()`
  can still allocate an unbounded string when a provider sends one malformed line or never terminates
  an event.
- Valid long-running generations can contain many small events and should not fail merely because
  their aggregate output exceeds a local buffered-response limit.

Implications:

- Chat, Responses, and Anthropic streaming share one byte-first SSE reader; field bytes are counted
  before UTF-8 decoding, and event names plus multiline data retain their existing adapter boundary.
- `AiStreamEventTooLargeException` reports only maximum and observed byte counts. Existing stream
  failure handling closes the body, releases concurrency capacity, and emits metadata-safe events.
- Core and Spring Boot default and named clients can tune the ceiling independently. This work
  changes no coordinate, tag, version, or Release.

## 2026-08-08 - Bound Serialized Requests Before Transport Publication

Decision: Apply a configurable 16 MiB default ceiling to the final provider JSON for Chat,
Responses, and Embeddings. Count UTF-8 without allocating transport bytes, and reject locally before
an HTTP attempt rather than adding request content to diagnostics.

Context:

- Application input can include large embedding batches, data URLs, prompts, schemas, and tool
  definitions; a configuration mistake can otherwise create another full transport copy and upload.
- Provider adapters intentionally own serialization, so their completed body is the only common
  place to enforce an exact provider-neutral wire-size boundary.

Implications:

- `AiRequestTooLargeException` exposes only configured and observed byte counts. Rejected requests
  emit one ordinary logical-call failure but no attempt, retry, or payload event.
- The boundary does not claim to limit application-owned objects or the adapter's initial JSON string;
  it prevents the subsequent transport allocation and provider upload.
- Core and Spring Boot default and named clients tune the limit independently. This work changes no
  coordinate, tag, version, or Release.

## 2026-08-09 - Bound Cross-Call Retries with Success-Refilled Tokens

Decision: Add an optional atomic retry-token budget to each client executor. Consume one token when
a retry is scheduled and restore one after each 2xx response, capped at the configured capacity.

Context:

- A finite attempt count bounds one logical call but still allows many simultaneous transient
  failures to multiply provider traffic at the same time.
- A second retry queue would add waiting threads, interact with call deadlines, and postpone pressure
  instead of bounding it; a time-based refill task would add lifecycle and scheduler ownership.
- The immutable `RetryPolicy` can be reused across clients, so mutable tokens cannot safely live in
  the policy object itself.

Implications:

- Omitted capacity preserves existing retry behavior, zero suppresses all retries, and a positive
  capacity is shared by Chat, Responses, and Embeddings calls using one `AiClient`.
- Budget exhaustion returns the current bounded provider response or throws the current transport
  failure. It emits no retry-scheduled event, performs no backoff, and makes no extra HTTP attempt.
- A successful response restores gradual retry capacity; isolated failure-then-success calls remain
  budget-neutral, while sustained outages exhaust tokens and stop amplification.
- Retry reservations abandoned before another attempt begins are returned. Spring default and named
  clients own separate budgets, and no coordinate, version, tag, or Release changes.

## 2026-08-10 - Observe Retry-Budget Exhaustion as Terminal Events

Decision: Emit one metadata-safe event when a retryable failure cannot reserve a retry token, and
translate it into logs, counters, and an instantaneous trace span. Do not export a live token gauge.

Context:

- M13 deliberately emits no retry-scheduled event when the shared budget denies retry pressure, so
  operators otherwise cannot distinguish budget exhaustion from an ordinary terminal attempt.
- Available tokens change concurrently and are meaningful only within one executor. A live gauge
  would require polling and client identity semantics that the shared named-client listener avoids.
- Capacity, model, endpoint, and provider payload fields are unnecessary to answer whether local
  retry pressure is being suppressed and could expose configuration or increase cardinality.

Implications:

- `AiRetryBudgetExhaustedEvent` contains only operation, stream flag, failed attempt, and optional
  status code. Status and transport paths emit it exactly when token reservation fails.
- Maximum-attempt termination, disabled retries, and unlimited budgets do not emit exhaustion; the
  original provider response or transport exception remains the caller-visible failure.
- Logging uses the failure level, in-memory metrics expose a cumulative count, Micrometer exports a
  bounded-tag counter, and OpenTelemetry emits an instantaneous error span. None expose live token
  levels, capacity, model, URL, path, payload content, or a named-client dimension.
- This unreleased observability work changes no coordinate, version, tag, or Release.

## 2026-08-11 - Break Sustained Outages Per Client After Retry Completion

Decision: Add an optional consecutive-failure circuit breaker owned by each `AiClient`. Evaluate one
final HTTP or transport outcome after retries, reject open calls before transport, and admit exactly
one recovery probe after a monotonic cooldown.

Context:

- Attempt limits and retry budgets bound amplification but still permit every logical call's first
  attempt during a sustained provider outage.
- Counting individual retry attempts would open faster for clients with more aggressive retry policy
  even when the application-visible failure rate is identical.
- A background scheduler or global registry would add lifecycle and identity concerns that do not
  belong in a small provider-neutral client.

Implications:

- Omission preserves existing behavior. Configured final statuses and terminal transport failures
  advance one shared per-client sequence; other provider responses reset it, while cancellation,
  deadline, parsing, and local boundary failures remain neutral.
- Open calls throw metadata-safe `AiCircuitOpenException` with `CIRCUIT_OPEN`, emit no attempt or
  payload diagnostic, and revalidate admission after any concurrency wait.
- One half-open call probes recovery. Generation tracking prevents older concurrent results from
  overwriting a newer open or closed state, and an unused probe reservation becomes eligible again.
- Default and named Spring clients own independent state. The breaker is process-local, shares state
  across a client's operations, and changes no coordinate, version, tag, or Release.

## 2026-08-13 - Observe Circuit Breaker State Transitions Without Live State

Decision: Emit an enum-only lifecycle event for each circuit state transition and translate it into
logs, cumulative counters, and instantaneous trace spans. Do not add a state accessor or live gauge.

Context:

- A `CIRCUIT_OPEN` call outcome proves local rejection but does not identify when a breaker first
  opened, began probing, recovered, or returned to open without waiting for rejected traffic.
- Default and named clients may share one listener, so adding client identity would create new naming,
  configuration-disclosure, and metric-cardinality contracts.
- A half-open reservation can end through local cancellation or failure before testing the provider;
  reporting that path as probe failure would distort outage and recovery signals.

Implications:

- `AiCircuitBreakerEvent` exposes only validated previous state, current state, and reason enums.
  Threshold, probe-start, probe-success, probe-failure, and probe-abandonment paths are distinct.
- Transition delivery occurs synchronously with the breaker's synchronized state change. A listener
  failure while reserving a probe releases that reservation because no caller receives its permit.
- In-memory metrics retain a total and counts by reason; Micrometer uses bounded enum tags, and
  OpenTelemetry emits an instantaneous span. None include client, operation, model, URL, policy,
  status, exception, payload, or a live state value.
- Disabled breakers emit nothing, and this unreleased work changes no coordinate, version, tag, or
  Release.
