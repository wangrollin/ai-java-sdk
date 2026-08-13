# Changelog

This file records user-visible changes to `ai-java-sdk`. The repository follows Semantic Versioning;
work on `main` uses the next `-SNAPSHOT` version until a release is prepared and tagged.

## [Unreleased]

### Added

- Metadata-safe circuit-breaker transition events with bounded state and reason enums, plus logging,
  in-memory metrics, Micrometer, and OpenTelemetry integrations without a live state API.
- An optional per-client circuit breaker with consecutive terminal-failure thresholds, a single
  half-open recovery probe, typed local rejection, and independent Spring Boot client settings.
- Metadata-safe retry-budget exhaustion events with logging, in-memory metrics, Micrometer, and
  OpenTelemetry integrations, without exporting mutable token levels or client identifiers.
- Optional per-client retry-token budgets that bound cross-call retry amplification, recover on
  successful responses, and preserve the existing unlimited behavior when omitted.
- A 16 MiB default ceiling for serialized Chat, Responses, and Embeddings request bodies, enforced
  before transport publication with a content-safe `AiRequestTooLargeException`.
- A configurable 1 MiB default ceiling for each successful Chat or Responses SSE event, enforced
  before unbounded line allocation with a content-safe `AiStreamEventTooLargeException`.
- A 16 MiB default ceiling for JSON and provider-error response bodies buffered by Chat, Responses,
  and Embeddings calls, with per-client configuration and a typed `AiResponseTooLargeException`.
- Optional per-client waiting-call limits that reject excess work before transport with a typed
  `AiConcurrencyRejectedException` and metadata-safe `CONCURRENCY_REJECTED` logical-call outcome.
- One metadata-safe logical-call completion event across queueing, retries, parsing, and full stream
  lifetimes, with bounded outcomes and concurrency wait duration in logging, in-memory metrics,
  Micrometer, and OpenTelemetry integrations.
- Per-call stream idle timeouts that bound each blocked Chat or Responses body
  read, close stalled streams, preserve caller processing time between deltas,
  and report a distinct `AiStreamIdleTimeoutException` through safe lifecycle events.
- Optional fair per-client concurrency limits across Chat, Responses, Embeddings, retries, and full
  streaming lifetimes, with cancellation- and deadline-aware queue waits and independent Spring
  Boot configuration for default and named clients.
- Per-call `AiCallOptions` with thread-safe cancellation tokens and end-to-end total timeouts across
  Chat, Responses, Embeddings, retry waits, and complete streaming consumption.
- Dedicated `AiCallCancelledException` and `AiDeadlineExceededException` failure types, safe
  lifecycle telemetry, deterministic fake-client pre-cancellation behavior, and a compiled usage
  example.

### Changed

- HTTP attempts now use a cancellable asynchronous transport future behind the existing synchronous
  client contracts; methods without call options retain their previous behavior.

## [0.3.0] - 2026-07-31

### Added

- Strict `FakeAiClient` interaction expectations that run request assertions at call time and a
  `verifyComplete()` check that detects configured outcomes the application never consumed.
- A Spring Boot `AiClientRegistry` for fully independent named provider clients, with backward-compatible
  default-client injection, safe Actuator summaries, and a compiled dual-client RAG example.
- An asynchronous support-ticket triage workflow with bounded application-owned queue and job-state
  seams, `202 Accepted` submission, polling, safe failure codes, and deterministic fake-client tests.
- A compiled Spring Boot PostgreSQL/pgvector RAG example with durable document upserts, cosine HNSW
  retrieval, safe HTTP error mapping, deterministic fake-store tests, and optional Testcontainers
  integration coverage.
- A typed, synchronous Embeddings API with batch input, request-level model overrides, optional
  dimensions, ordered vector results, and token usage metadata for OpenAI-compatible providers.
- Embedding support in `FakeAiClient`, Spring Boot auto-configuration, lifecycle telemetry, redacted
  diagnostics, and the opt-in live compatibility probe.
- A compiled Spring Boot knowledge-base RAG example using a synthetic corpus, in-memory cosine
  retrieval, grounded chat generation, and deterministic fake-client tests.
- Smart retry scheduling with standard `Retry-After` support, an independent provider-delay cap,
  configurable local-backoff jitter, and safe retry lifecycle events across logging, metrics, and
  tracing integrations.
- An optional read-only Spring Boot Actuator endpoint that exposes SDK version, provider protocol,
  preset, local adapter capabilities, and retry state without credentials or provider payloads.

### Changed

- The released modules now use stable `0.3.0` coordinates.
- Clients and Spring Boot applications can configure a dedicated default Embedding model while
  retaining the generation default as a backward-compatible fallback.
- Default payload diagnostics redact embedding vectors in addition to prompts, model output, tool
  arguments, and credentials.
- The full reactor now has a dedicated Spring Boot 3.5 compatibility profile and CI path alongside
  the default Spring Boot 4 build.
- Spring Boot retry properties now expose `respect-retry-after`, `max-retry-after`, and
  `jitter-factor` while keeping retries disabled by default.

## [0.2.0] - 2026-07-17

### Added

- OpenAI-compatible Responses API support for typed inputs, image references, function tools,
  structured output, background requests, and streaming.
- Anthropic Claude Messages support for chat, streaming text, and basic function-tool calls behind
  the existing `AiChatClient` API.
- Provider selection and presets, with a compatibility evidence matrix that separates configuration
  shortcuts from live-provider claims.
- Optional Micrometer and OpenTelemetry modules built on metadata-only lifecycle events.
- A Spring Boot support-ticket triage example with structured output, safe telemetry, an HTTP
  boundary, and in-memory tests.
- Expanded `FakeAiClient` fixtures and testing guidance for request assertions, ordered failures,
  tool calls, and stream-consumption failures.
- An opt-in, credential-free-by-default workflow for recording live-provider compatibility evidence.

### Changed

- The minimum runtime and build baseline is Java 17 instead of Java 25; CI verifies Java 17 and a
  current JDK.
- Runtime clients must configure a base URL explicitly. Provider presets expose reference endpoints
  but do not silently select a production endpoint.
- Provider wire formats now translate through an internal neutral protocol while the public chat and
  Responses APIs remain Java-first.
- Project positioning now focuses on production Java and Spring Boot backend adoption rather than
  broad provider or agent-framework coverage.

### Fixed

- Streaming cleanup and lifecycle behavior now cover caller cancellation and failures that occur
  while consuming a stream.
- Documentation examples are compiled or backed by focused tests to reduce drift from public APIs.

See [`docs/UPGRADING.md`](docs/UPGRADING.md) before moving an application from `0.1.0` to `0.2.0`.

## [0.1.0]

- Added synchronous and streaming OpenAI-compatible chat completions.
- Added typed requests and responses, provider error handling, configurable timeouts and retries,
  Spring Boot auto-configuration, safe lifecycle events, redacted diagnostics, and `FakeAiClient`.
- Established the initial Java-first SDK foundation.

[Unreleased]: https://github.com/wangrollin/ai-java-sdk/compare/v0.3.0...HEAD
[0.3.0]: https://github.com/wangrollin/ai-java-sdk/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/wangrollin/ai-java-sdk/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/wangrollin/ai-java-sdk/releases/tag/v0.1.0
