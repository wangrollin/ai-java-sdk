# Project State

## Long-Term Vision

`ai-java-sdk` is a production-ready Java SDK for adding AI calls to Java and Spring Boot backend
services without rebuilding retries, streaming cleanup, safe logs, metrics, tracing, tests, and
provider configuration around every model integration. The project should grow through pure AI
coding in small, verifiable steps: each iteration should either improve production reliability,
reduce future uncertainty, or make the SDK easier for Java teams to adopt safely.

The long-term goal is not to chase every provider feature immediately or become a general-purpose
agent framework. The SDK should preserve a Java-first public API, keep provider-specific wire details
behind stable boundaries, and make operational concerns such as retries, streaming, diagnostics,
metrics, tracing, and testing support first-class.

## Current Milestone

Name: M17 - Circuit Breaker Transition Telemetry

Status: completed (2026-08-13)

Goal:

- Expose historical circuit opening and recovery transitions without a live-state query API.
- Keep event fields bounded and safe when one listener serves several clients.
- Preserve accurate provider-recovery semantics when a half-open probe is abandoned locally.

Completion criteria:

- Configured breakers emit validated enum-only events for open, half-open, close, probe failure, and
  probe abandonment transitions; disabled breakers remain silent.
- Events expose no client, operation, model, endpoint, policy, status, exception, or provider content.
- Logging, in-memory snapshots, Micrometer, and OpenTelemetry translate the same historical signal.
- Static review confirms transition emission remains atomic with state changes and adds no coordinate,
  version, tag, Release, or live-state API work.

## M2 Audit Result

M2 - Production Java Backend Adoption: completed on 2026-07-16. All six completion criteria were
confirmed from repository evidence, and `mvn verify` completed successfully across the full reactor.
The remaining non-OpenAI live-provider verification is an external, credential-dependent activity.
It was initially tracked in M3 and was later retained as optional compatibility work rather than a
`v0.2.0` release gate.

## Recent Progress

- 2026-08-13: Added metadata-safe circuit-breaker transition events with validated state/reason
  combinations. Logging, in-memory snapshots, Micrometer, and OpenTelemetry expose opening, probe,
  recovery, and local-abandonment signals without client identity or a live breaker-state API.
- 2026-08-12: Added a configurable 16 MiB default ceiling for cumulative generated Chat and
  Responses output. Synchronous results and lazy streams count application-visible UTF-8 text and
  tool-argument bytes without retaining content; overflow raises a metadata-only typed failure, and
  default and named Spring clients configure the boundary independently.
- 2026-08-11: Added optional per-client circuit breakers across Chat, Responses, and Embeddings.
  Final configured statuses and transport failures drive a consecutive threshold; open circuits
  reject locally, and a single monotonic half-open probe controls recovery without shared global state.
- 2026-08-10: Added a metadata-safe event for retries suppressed specifically by budget exhaustion.
  Logging, in-memory snapshots, Micrometer, and OpenTelemetry expose bounded event/count signals
  without live token state, capacity, model, endpoint, payload, or named-client dimensions.
- 2026-08-09: Added optional success-refilled retry-token budgets shared by Chat, Responses, and
  Embeddings calls on one client. Exhaustion preserves the current provider or transport failure
  without another attempt, while default and named Spring clients own independent capacity.
- 2026-08-08: Added a configurable 16 MiB ceiling for serialized Chat, Responses, and Embeddings
  request bodies. Exact UTF-8 counting happens before transport publication; typed metadata-only
  overflow produces no HTTP attempt, retry, or payload diagnostic, and default and named Spring
  clients configure the boundary independently.
- 2026-08-07: Added a configurable 1 MiB default ceiling for each successful Chat, Responses, or
  Anthropic SSE event. Raw field bytes are bounded before string allocation, the count resets between
  events, and typed content-safe overflow follows existing response cleanup and failure telemetry.
- 2026-08-06: Added a configurable 16 MiB default ceiling for buffered Chat, Responses, Embeddings,
  and stream-opening error bodies. Declared and incrementally observed overflow closes transport and
  raises a metadata-only typed failure; default and named Spring clients configure limits separately.
- 2026-08-05: Added optional per-client waiting-call limits on top of the existing fair active-call
  bulkhead. Full queues now reject before transport with a typed exception and bounded logical-call
  outcome; zero enables fail-fast admission, default and named Spring clients configure capacity
  independently, and omission preserves the previous unbounded queue behavior.
- 2026-08-04: Added one metadata-safe logical-call completion event across Chat, Responses, and
  Embeddings queueing, retries, parsing, and full stream lifetimes. Bounded outcomes and actual
  concurrency wait durations now feed logging, in-memory snapshots, Micrometer, and OpenTelemetry
  without provider identifiers, payload data, version changes, or Release work.
- 2026-08-03: Added optional per-call stream idle timeouts for Chat and Responses body reads. The
  timer runs only during a blocked read, raises a distinct typed failure, and reuses existing stream
  cleanup, safe lifecycle event, and concurrency-permit paths. Defaults, coordinates, and release
  state remain unchanged.
- 2026-08-02: Added optional fair per-client concurrency limits across Chat, Responses, Embeddings,
  retries, and streaming lifetimes. Queue waits observe per-call cancellation and total deadlines;
  Spring Boot default and named clients configure limits independently, while omission remains
  unbounded and no version or Release work is performed.
- 2026-08-01: Added call-level `AiCallOptions`, thread-safe cancellation tokens, distinct cancellation
  and deadline exceptions, cancellable HTTP futures, control-aware retry waits, and full-lifetime
  streaming cleanup across Chat, Responses, and Embeddings. Existing methods remain compatible,
  `FakeAiClient` supports deterministic pre-cancellation checks, and no version or Release work was
  performed.
- 2026-07-31: Prepared the stable `v0.3.0` release after completing the M4 Embeddings, RAG,
  retry-control, Actuator, asynchronous workflow, named-client, and strict testing work. Stable
  coordinates and release documentation are aligned for deterministic GitHub Release publication.
- 2026-07-30: Added strict `FakeAiClient` interaction expectations across Chat, Responses,
  streaming, and Embeddings calls. Tests can use standard Java assertion callbacks at invocation
  time and call `verifyComplete()` to detect expected interactions that never occurred, while the
  existing outcome methods and immutable request histories remain compatible.
- 2026-07-29: Added fully independent Spring Boot named clients through an immutable
  `AiClientRegistry`, retained the existing default client and narrow-interface injection behavior,
  extended Actuator with metadata-safe named summaries, and updated the in-memory RAG example to
  use separate generation and Embeddings clients. Existing telemetry hooks are shared and remain
  aggregated without adding client names as metric or trace dimensions. The default Spring Boot 4
  and Spring Boot 3.5 full-reactor verification paths both pass.
- 2026-07-28: Extended the support-ticket triage example with a bounded application-owned queue,
  asynchronous `202 Accepted` submission, job polling, safe terminal error codes, and deterministic
  consumer and controller tests. The runnable adapter is intentionally process-local; production
  broker, persistence, idempotency, redelivery, and dead-letter policy remain application-owned.
- 2026-07-27: Added an optional `/actuator/aisdk` endpoint for the starter-managed client. It
  reports only SDK version, provider protocol, preset, local adapter capabilities, and retry state;
  it omits credentials and operationally sensitive configuration and never calls the provider.
  The default and Spring Boot 3.5 full-reactor verification paths both pass.
- 2026-07-26: Added an application-owned PostgreSQL/pgvector RAG example with durable document
  upserts, cosine HNSW retrieval, deterministic fake-store tests, and an optional Testcontainers
  integration profile. The SDK core remains storage-neutral.
- 2026-07-25: Extended the v0.3.0 production control plane with bounded `Retry-After` parsing,
  configurable local-backoff jitter, Spring Boot properties, and retry scheduling events for logs,
  in-memory metrics, Micrometer, and OpenTelemetry. Deterministic tests cover delta-seconds,
  HTTP-date, invalid-header fallback, interruption, event ordering, and safe telemetry fields.

- 2026-07-24: Added a dedicated default Embedding model to the core builder and Spring Boot
  configuration. Request-level model overrides remain highest precedence, while configurations that
  omit the new setting continue to use the generation default. The RAG example now demonstrates
  client-level model selection instead of repeating model overrides in application code.
- 2026-07-23: Added a full-reactor Spring Boot 3.5 compatibility profile and dedicated Java 17 CI
  verification. The starter, support-ticket triage example, and knowledge-base RAG example pass with
  Spring Boot 3.5.16 and Spring Framework 6.2.19 without changing the Java public API; Spring Boot 4
  remains the default dependency line.
- 2026-07-17: Started M4 on `0.3.0-SNAPSHOT` with a typed OpenAI-compatible Embeddings API, batch
  requests, ordered vector results, usage metadata, safe vector redaction, fake-client fixtures,
  Spring Boot injection, and an optional live compatibility capability. Added a compiled in-memory
  RAG example using a synthetic corpus, cosine retrieval, separate embedding/chat models, and
  deterministic tests without a vector-store abstraction. Full `mvn verify` passed across all seven
  reactor modules; the remaining M4 step is explicit `v0.3.0` release preparation and publication.
- 2026-07-17: Prepared stable `0.2.0` coordinates and GitHub Release documentation for the four
  reusable SDK modules. Live-provider verification remains opt-in compatibility work and is not a
  release gate; compatibility claims remain limited to recorded evidence.
- 2026-07-16: Audited M2 against its six completion criteria; all criteria are satisfied by the
  README, Spring Boot workflow example, testing guidance, observability examples, compatibility
  matrix, and Java 17 CI/build configuration. `mvn verify` passed for the complete reactor, so M3
  now focuses on release readiness and the first model-specific live compatibility record.

- 2026-07-15: Moved post-v0.1.0 development to `0.2.0-SNAPSHOT`, added a changelog and focused
  upgrade guide covering explicit base URLs, the Java 17 baseline, provider selection, and supported
  module combinations; corrected contributor documentation that still required Java 25.
- 2026-07-14: Added an opt-in, metadata-only live-provider compatibility probe for chat, streaming,
  tool calling, structured JSON output, and Responses API behavior; documented a credential-safe
  workflow and evidence record format without adding external calls to the default Maven or CI path.
- 2026-07-14: Added focused `FakeAiClient` testing guidance and a build-compiled application example
  covering structured-output request assertions, tool-call fixtures, scripted fallback, stream-opening
  failures, and stream-consumption failures; added regression coverage for structured request history
  and ordered failure/success outcomes.
- 2026-07-14: Lowered the published bytecode and build baseline from Java 25 to Java 17 after
  confirming that current dependencies and SDK language features support it; CI now verifies the
  full reactor on Java 17 and Java 25.
- 2026-07-13: Added `docs/COMPATIBILITY.md` to separate SDK-verified capabilities from preset-only
  provider configuration and unsupported protocol claims across chat, streaming, tool calling, JSON
  output, and Responses API behavior.
- 2026-07-12: Added a README backend adoption quick path that connects the first-screen value
  proposition to the Spring Boot starter, the `support-ticket-triage` REST workflow, metadata-only
  telemetry, and `FakeAiClient` tests for service and HTTP boundaries.
- 2026-07-12: Introduced an internal provider-neutral turn protocol for typed content blocks,
  function tools/tool calls, usage, and stream events; OpenAI Chat Completions, OpenAI Responses,
  and Claude Messages adapters now translate through that boundary while preserving existing public
  chat and response APIs.
- 2026-07-12: Added a thin HTTP REST boundary to the Spring Boot `support-ticket-triage` example,
  including safe exception mapping and `FakeAiClient` controller tests that verify structured output
  requests without leaking model text or SDK failure details.
- 2026-07-11: Added a compiled Spring Boot `support-ticket-triage` workflow example that combines
  structured JSON output, externalized starter configuration, metadata-only lifecycle logging, and
  `FakeAiClient` tests for prompt assembly, schema requests, parsing failures, and SDK failures.
- 2026-07-11: Added focused compatibility coverage for caller-side early stream close across chat streams, Responses streams, and lifecycle events; no production code change was needed because the current stream implementation already treats early close as normal cancellation.
- 2026-07-11: Repositioned M2 around production Java backend adoption: Spring Boot workflow
  examples, testing support, safe observability, compatibility evidence, and explicit adoption
  risks now take priority over broad provider expansion.
- 2026-07-11: Established long-running AI coding project state docs to make future iterations more deliberate and easier to resume.
- v0.1.0: Completed the initial foundation: synchronous chat, streaming, typed request and response objects, provider errors, configurable client options, retries, and in-memory test support.
- Post-v0.1.0: Added OpenAI-compatible chat and Responses API clients, tool-calling plumbing, structured output hints, image input references, background mode requests, diagnostics, metrics hooks, optional Micrometer and OpenTelemetry support, Spring Boot auto-configuration, provider presets, and compiled examples.

## Known Risks

- Provider-specific features can leak into the public API if extension work is not kept behind clear adapter boundaries.
- Observability can become unsafe if future events include prompts, outputs, raw bodies, API keys, or tool arguments by default.
- Streaming behavior is easy to regress because failures often happen in timeout, interrupted network, partial output, and resource cleanup paths.
- Call cancellation is cooperative at the SDK boundary; application-owned work performed before or
  after the client invocation still needs its own cancellation policy.
- A streaming call retains its concurrency slot until callers close or fully consume the stream;
  leaked streams can therefore hold capacity just as they can leak response bodies.
- A stream idle timeout only runs while application code is actively reading; callers that abandon
  a returned stream without closing it can still retain its HTTP body and concurrency slot.
- The stream-event limit protects allocation per SSE event, not cumulative output volume; applications
  expecting unusually large single tool-argument events may need to raise the per-client default.
- The request limit runs after provider JSON serialization, so it prevents an additional transport
  copy and upload but cannot bound application-owned input objects or the adapter's initial string.
- Logical-call telemetry is terminal rather than a live gauge; an abandoned unclosed stream cannot
  emit its completion or expose a current queue-depth snapshot.
- Bounded admission is local to one client and does not replace application-wide request limits,
  provider quotas, or an explicit retry/backpressure policy for rejected work.
- Retry budgets are process-local and do not limit first attempts; deployments still need appropriate
  active-call limits and provider-side quotas, especially across multiple application instances.
- Retry-budget exhaustion telemetry is cumulative and event-based; it intentionally does not expose
  remaining tokens or distinguish named clients that share one listener.
- Circuit breakers are process-local and shared across operations on one client. They do not
  coordinate application instances, and a failing provider capability can temporarily protect the
  client's other capabilities until the single recovery probe succeeds.
- Circuit-breaker transition telemetry is historical and intentionally omits client identity; a
  shared listener cannot attribute transitions to individual default or named clients.
- Documentation can drift from implementation unless examples and verification commands remain part of normal Maven checks.
- JUnit snippets in the testing guide are documentation rather than compiled test sources; the
  framework-neutral example and focused `FakeAiClientTest` coverage must remain aligned with them.
- Provider presets are now documented separately from compatibility claims, but most non-OpenAI
  OpenAI-compatible presets still lack live-provider verification.
- Live-provider verification is deliberately manual and model-specific; recorded evidence can become
  stale when providers change model behavior or protocol compatibility.
- GitHub Release assets are not a Maven repository; adopters must build and install the tag locally
  or manage downloaded jars and their transitive dependencies explicitly.
- The Embeddings API currently targets OpenAI-compatible wire behavior; provider presets still need
  model-specific live evidence before compatibility claims are promoted.
- The RAG examples use synthetic corpora and startup embedding calls; production applications still
  own document ingestion, chunking, deletion synchronization, tenancy, index refresh, and
  availability strategy. The pgvector module is an example, not a general storage contract.
- If the project stays at the low-level client layer, users may choose official SDKs or handwritten
  HTTP clients instead.
- The asynchronous triage adapter is bounded but process-local: jobs disappear on restart, and real
  deployments still own durable messaging, state persistence, idempotency, redelivery, and dead-letter
  policy.

## Next Candidates

1. Record optional model-specific Embeddings compatibility evidence without credentials or vectors.
2. Collect application feedback before promoting the example-owned pgvector seam into any reusable
   vector-store abstraction.
3. Collect operational feedback on circuit transition signals before adding client identity or any
   live breaker-state API.

## Long-Term Goal Review

The recommended direction is now narrower and more adoption-focused: build a production-ready
Java/Spring backend AI integration SDK. Future work should prioritize backend workflow evidence,
testing support, safe observability, and verified provider compatibility over broad API surface area
or agent-framework ambitions. The Java 17 baseline supports this direction and does not require a
change to the long-term goal.
