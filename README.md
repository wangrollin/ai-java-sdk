# ai-java-sdk

[![CI](https://github.com/wangrollin/ai-java-sdk/actions/workflows/ci.yml/badge.svg)](https://github.com/wangrollin/ai-java-sdk/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/java-17%2B-orange.svg)](pom.xml)

`ai-java-sdk` is a production-ready Java SDK for adding AI calls to backend services without
rebuilding retries, streaming cleanup, safe logs, metrics, tracing, tests, and provider
configuration around every model integration.

The goal of this project is not to be another thin wrapper around a model provider's HTTP API. It is
intended to give Java and Spring Boot teams a practical integration layer for reliable, observable,
testable, and provider-flexible AI features in real backend systems.

## Why This Project Exists

AI APIs are easy to call once, but harder to operate well in a Java backend. Production systems need
more than request and response objects. They need predictable timeouts, retries, streaming behavior,
typed models, safe logging, metrics, tracing, test doubles, and clean integration with Spring Boot
configuration.

`ai-java-sdk` aims to bring those concerns into one coherent SDK so Java teams can focus on product
behavior instead of rebuilding the same infrastructure around every provider.

## Core Value

- **Production-safe by default**: treat timeouts, retries, errors, streaming cleanup, and sensitive
  telemetry as first-class SDK concerns.
- **Spring Boot ready**: expose configuration binding and dependency injection so backend services
  can adopt AI calls without custom wiring in every application.
- **Test AI code without API calls**: provide narrow client interfaces and an in-memory fake so CI
  can assert prompts, generation options, failures, and stream behavior without credentials.
- **OpenAI-compatible provider switching**: support OpenAI-compatible APIs first, with presets and
  compatibility evidence added only when they provide real backend adoption value.

## Completed Foundation

The v0.1.0 release includes the small, reliable foundation originally planned for the first
implementation milestone:

- [x] A minimal chat API for synchronous responses.
- [x] A streaming API for incremental model output.
- [x] Typed request and response objects.
- [x] Consistent error handling across provider responses.
- [x] Configurable base URL, API key, model, timeout, and retry behavior.
- [x] Test utilities for mocking model responses in application tests.

## Completed Capabilities

The SDK now includes the first production-oriented layers around that foundation:

- [x] OpenAI-compatible chat completions and Responses API clients.
- [x] Tool-calling request and response plumbing for chat completions.
- [x] Tool-calling request and response plumbing for Responses API calls.
- [x] Structured JSON output hints for chat completions and Responses API calls.
- [x] Responses API image input references, function-tool plumbing, and background mode requests.
- [x] Anthropic Claude Messages API adapter for chat, streaming text, and basic tool calling.
- [x] Request/response diagnostics with conservative redaction.
- [x] Safe lifecycle events, dependency-free metrics hooks, optional Micrometer metrics, and optional OpenTelemetry tracing.
- [x] Spring Boot auto-configuration for configuration binding and dependency injection.
- [x] Internal provider adapter boundary with OpenAI-compatible support as the default implementation.
- [x] Provider presets for common OpenAI-compatible model services and Anthropic.
- [x] Batch-oriented OpenAI-compatible Embeddings API with ordered vectors and token usage.
- [x] Per-call cancellation and end-to-end timeouts across synchronous, retrying, and streaming operations.
- [x] Per-call stream idle timeouts for stalled Chat and Responses body reads.
- [x] Optional per-client active and waiting-call limits with cancellation-aware backpressure and
  fail-fast overload rejection.
- [x] Optional success-refilled retry budgets that bound amplification across concurrent calls and
  expose metadata-safe exhaustion signals.
- [x] Optional per-client circuit breakers that suppress first attempts during sustained outages and
  expose metadata-safe state-transition signals.
- [x] Bounded serialized request bodies with an adjustable 16 MiB default and typed local failure.
- [x] Bounded buffered response bodies with an adjustable 16 MiB default and typed overflow failure.
- [x] Compilable examples for chat, streaming, responses, tool calling, diagnostics, metrics, and tests.

## Spring Boot Workflow Example

For a backend-oriented adoption path, see `examples/support-ticket-triage`. It is a small Spring
Boot workflow that accepts support tickets over synchronous or asynchronous HTTP boundaries, uses
the starter configuration, requests structured JSON output for routing, wires metadata-only
lifecycle logging, and tests the service, job consumer, and controllers with `FakeAiClient` instead
of API keys or sockets.

For retrieval-augmented generation, `examples/knowledge-base-rag` embeds a synthetic corpus in one
batch, performs in-memory cosine retrieval, and sends selected context through `AiChatClient`. It
uses the starter's named-client registry to keep generation and Embeddings on independently
configured provider boundaries while leaving durable vector storage, ingestion, and chunking to
the application.

The `examples/knowledge-base-pgvector` module shows the durable variant with PostgreSQL and the
pgvector extension. It keeps the storage seam application-owned, creates a fixed-dimension vector
table and cosine HNSW index, upserts the synthetic corpus at startup, and exposes the same
`GET /knowledge/answer?question=...` endpoint. Configure `RAG_DB_URL`, `RAG_DB_USERNAME`, and
`RAG_DB_PASSWORD` at runtime. The default Maven build uses deterministic fake-store tests; run
`mvn -Ppgvector-it -pl examples/knowledge-base-pgvector -am verify` for the real Testcontainers
integration checks.

## Backend Adoption Quick Path

For a Spring Boot backend team, the shortest path is:

1. Add `ai-java-sdk-spring-boot-starter` and configure `ai.sdk.*` from environment-backed
   application properties.
2. Depend on the narrow interface the service needs: `AiChatClient`, `AiResponseClient`, or
   `AiEmbeddingClient`.
3. Model the AI boundary as ordinary backend code: assemble prompts, request structured JSON when
   the service needs typed routing decisions, and keep lifecycle logging metadata-only by default.
4. Test the service and HTTP boundary with `FakeAiClient`, asserting prompt assembly, structured
   output requests, SDK failures, and controller error mapping without API keys or sockets.

The `examples/support-ticket-triage` module follows this path end to end. It keeps the original
`POST /support-tickets/triage` synchronous endpoint and also exposes
`POST /support-tickets/triage-jobs` plus `GET /support-tickets/triage-jobs/{jobId}` for asynchronous
submission and polling. Safe telemetry and job state stay outside the model payload, and tests use
the in-memory fake without sockets or credentials.

## Roadmap

Future work should prove that the SDK helps real Java backend teams adopt AI safely, not just expose
more provider fields:

- **Backend workflow evidence**: keep synchronous, queued, and retrieval workflows realistic while
  leaving durable brokers, persistence, and application policy outside the reusable SDK API.
- **Testing experience**: expand the fake client and examples so application tests can cover prompt
  assembly, fallback behavior, tool calls, structured output, failures, and streaming errors.
- **Compatibility evidence**: document which OpenAI-compatible providers have been verified for chat,
  streaming, tool calling, JSON output, Responses API, and Embeddings behavior. The current evidence matrix lives
  in [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md).
- **Production control plane**: continue hardening timeout, cancellation, retry, telemetry, and
  redaction behavior before adding broader provider-specific abstractions.
- **Adoption readiness**: keep examples compiled, publish clear migration and release notes, and
  preserve the Java 17 minimum baseline in CI so the SDK remains usable by established Java/Spring
  backend teams.

## Current Status

The v0.1.0 foundation has been released. It already contains the production integration pieces that
make the project more than a model API wrapper: OpenAI-compatible chat completions and Responses API
clients, Anthropic Claude Messages chat support, streaming, tool-calling plumbing, structured output
hints, safe lifecycle events, optional Micrometer metrics, optional OpenTelemetry tracing, redacted
payload diagnostics, Spring Boot auto-configuration, provider presets, and in-memory testing support.

The SDK targets Java 17 bytecode and verifies the full build on both Java 17 and Java 25. The default
build uses Spring Boot 4, while a dedicated compatibility profile verifies the starter and both
compiled Spring examples against Spring Boot 3.5. This keeps the minimum runtime aligned with
established Spring backend environments while continuously checking compatibility with a current JDK.

OpenAI-compatible APIs remain the default provider path. Anthropic support is implemented as a focused
internal adapter for Claude Messages API chat calls; it intentionally does not pretend that Claude
Messages is the same protocol as OpenAI Responses API. Provider presets are configuration shortcuts,
not live compatibility promises; see [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md) for the current
evidence level behind each preset and capability.

## Requirements

- JDK 17 or newer
- Maven 3.9+

## Version Status

`v0.3.0` is the latest tagged release. It includes the M4 Embeddings, RAG, retry control,
Actuator, asynchronous workflow, named-client, and testing improvements. Releases are distributed
through GitHub Releases rather than a public Maven repository. Build the tag locally with
`mvn install`, or download the release assets from GitHub when managing the jars directly, and keep
all SDK modules on the same version.

The current `main` branch additionally contains unreleased per-call cancellation, end-to-end and
stream-idle timeout controls, optional per-client concurrency limits, bounded waiting queues,
logical-call telemetry, and request, buffered-response, and streaming-event size limits. Its Maven
coordinates intentionally remain unchanged for this development iteration; no newer artifact or
GitHub Release has been published.

See [`CHANGELOG.md`](CHANGELOG.md) for release contents and
[`docs/UPGRADING.md`](docs/UPGRADING.md) for the `0.1.0` to `0.2.0` migration requirements.

Validate the project locally with:

```shell
mvn verify
```

Run the same full-reactor verification against Spring Boot 3.5 with:

```shell
mvn -Pspring-boot-3 verify
```

The compatibility profile currently pins Spring Boot 3.5.16 and its matching Spring Framework
6.2.19 line. This is evidence for the maintained 3.5 line, not a claim that every earlier Spring
Boot 3.x release has been verified.

`mvn verify` also compiles the example sources under `core/src/examples/java` so public usage snippets
stay aligned with the current API without being packaged into the runtime jar.

## Minimal Usage

The first implementation milestone supports synchronous and streaming OpenAI-compatible chat completions.

```java
import io.wangrollin.ai.client.AiClient;
import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiCancellationTokenSource;
import io.wangrollin.ai.client.AiChatClient;
import io.wangrollin.ai.client.AiEmbeddingClient;
import io.wangrollin.ai.client.AiResponseClient;
import io.wangrollin.ai.client.AiProvider;
import io.wangrollin.ai.client.RetryPolicy;
import io.wangrollin.ai.event.AiEventListener;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiDeadlineExceededException;
import io.wangrollin.ai.error.AiStreamIdleTimeoutException;
import io.wangrollin.ai.chat.ChatDelta;
import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatResponseFormat;
import io.wangrollin.ai.chat.ChatResponse;
import io.wangrollin.ai.chat.ChatUsage;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.chat.ChatTool;
import io.wangrollin.ai.chat.ChatToolCall;
import io.wangrollin.ai.diagnostic.LoggingAiPayloadDiagnosticsListener;
import io.wangrollin.ai.event.AiMetricsSnapshot;
import io.wangrollin.ai.event.InMemoryAiMetricsListener;
import io.wangrollin.ai.event.LoggingAiEventListener;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.embedding.EmbeddingResult;
import io.wangrollin.ai.response.ResponseDelta;
import io.wangrollin.ai.response.ResponseInputMessage;
import io.wangrollin.ai.response.ResponseInputPart;
import io.wangrollin.ai.response.ResponseRequest;
import io.wangrollin.ai.response.ResponseResult;
import io.wangrollin.ai.response.ResponseStream;
import io.wangrollin.ai.response.ResponseTextFormat;
import io.wangrollin.ai.response.ResponseTool;
import io.wangrollin.ai.response.ResponseToolCall;

import java.time.Duration;
import java.util.List;

AiClient client = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .provider(AiProvider.OPENAI_COMPATIBLE)
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .defaultEmbeddingModel("text-embedding-3-small")
    .timeout(Duration.ofSeconds(30))
    .retryPolicy(RetryPolicy.defaultPolicy())
    .build();

ChatResponse response = client.chat(ChatRequest.builder()
    .message(ChatMessage.user("Hello"))
    .build());

System.out.println(response.text());
```

OpenAI-compatible embedding models are available through `AiEmbeddingClient`. Batch input returns
vectors ordered by provider input index. Configure a separate embedding default on the client when
generation and embedding calls use different models. A request-level model still takes precedence,
and clients without a separate embedding default retain the existing `defaultModel` behavior.

```java
AiEmbeddingClient embeddings = client;
EmbeddingResult result = embeddings.embed(EmbeddingRequest.builder()
    .inputs(List.of("first synthetic document", "second synthetic document"))
    .dimensions(256)
    .build());

List<Double> firstVector = result.embeddings().get(0).vector();
```

Request-level generation options can be set when a call needs to override the provider defaults:

```java
ChatResponse response = client.chat(ChatRequest.builder()
    .message(ChatMessage.system("Answer with concise engineering guidance."))
    .message(ChatMessage.user("How should I handle retries?"))
    .temperature(0.2)
    .topP(0.9)
    .maxTokens(300)
    .stopSequence("END")
    .build());
```

OpenAI-compatible structured output can be requested with either a JSON-object hint or a JSON
schema. The SDK validates that schema text is valid JSON before sending it, while keeping the
provider-specific wire format inside the HTTP adapter.

```java
ChatResponse response = client.chat(ChatRequest.builder()
    .message(ChatMessage.system("Return only JSON that matches the requested shape."))
    .message(ChatMessage.user("Summarize the deployment risk."))
    .responseFormat(ChatResponseFormat.jsonSchema("risk_summary", """
        {
          "type": "object",
          "properties": {
            "summary": { "type": "string" },
            "risk": { "type": "string", "enum": ["low", "medium", "high"] }
          },
          "required": ["summary", "risk"],
          "additionalProperties": false
        }
        """))
    .build());
```

Tool calling is supported as request/response plumbing: the SDK sends tool definitions to the
provider and returns requested tool calls, while the application remains responsible for executing
trusted business logic and sending the tool result back.

```java
ChatResponse response = client.chat(ChatRequest.builder()
    .message(ChatMessage.user("What is the weather in Shanghai?"))
    .tool(ChatTool.function("lookup_weather", "Look up current weather by city.", """
        {
          "type": "object",
          "properties": {
            "city": { "type": "string" }
          },
          "required": ["city"],
          "additionalProperties": false
        }
        """))
    .build());

for (ChatToolCall toolCall : response.toolCalls()) {
    if ("lookup_weather".equals(toolCall.name())) {
        String resultJson = "{\"temperatureCelsius\":21}";
        ChatResponse finalResponse = client.chat(ChatRequest.builder()
            .message(ChatMessage.user("What is the weather in Shanghai?"))
            .message(ChatMessage.tool(toolCall.id(), resultJson))
            .build());
        System.out.println(finalResponse.text());
    }
}
```

`ChatResponse` exposes the generated `text()` plus optional provider metadata such as `id()`, `model()`, `finishReason()`, and `usage()`. These fields are useful for diagnostics and request correlation; avoid logging API keys, prompts, or model outputs unless your application has explicit redaction and retention controls.

```java
ChatUsage usage = response.usage();
if (usage != null) {
    System.out.printf(
        "prompt=%s completion=%s total=%s%n",
        usage.promptTokens(),
        usage.completionTokens(),
        usage.totalTokens());
}
```

Safe lifecycle events can be connected to application logging, metrics, or tracing code. Event
payloads intentionally exclude API keys, prompts, model outputs, tool arguments, and raw provider
response bodies. Request events describe individual HTTP attempts; `callCompleted` is emitted once
for the whole logical call across concurrency queueing, retries, parsing, and returned-stream use.

```java
AiEventListener listener = new AiEventListener() {
    @Override
    public void requestSucceeded(io.wangrollin.ai.event.AiResponseEvent event) {
        System.out.printf(
            "operation=%s model=%s status=%s duration=%s%n",
            event.operation(),
            event.model(),
            event.statusCode(),
            event.duration());
    }

    @Override
    public void requestFailed(io.wangrollin.ai.event.AiFailureEvent event) {
        System.err.printf(
            "operation=%s status=%s message=%s%n",
            event.operation(),
            event.statusCode(),
            event.message());
    }

    @Override
    public void retryBudgetExhausted(
            io.wangrollin.ai.event.AiRetryBudgetExhaustedEvent event) {
        System.err.printf(
            "operation=%s attempt=%s status=%s retryBudgetExhausted=true%n",
            event.operation(),
            event.failedAttempt(),
            event.statusCode());
    }

    @Override
    public void circuitBreakerStateChanged(
            io.wangrollin.ai.event.AiCircuitBreakerEvent event) {
        System.out.printf(
            "circuit=%s->%s reason=%s%n",
            event.previousState(),
            event.currentState(),
            event.reason());
    }

    @Override
    public void callCompleted(io.wangrollin.ai.event.AiCallEvent event) {
        System.out.printf(
            "operation=%s outcome=%s duration=%s queue=%s%n",
            event.operation(),
            event.outcome(),
            event.duration(),
            event.queueDuration());
    }
};

AiChatClient observedClient = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .eventListener(listener)
    .build();
```

For a ready-to-use logging integration, attach `LoggingAiEventListener`. It uses JDK
`System.Logger` and formats only the safe lifecycle metadata exposed by the SDK event types.

```java
AiChatClient loggedClient = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .eventListener(LoggingAiEventListener.builder()
        .logStartedEvents(false)
        .build())
    .build();
```

For lightweight metrics without adding a telemetry dependency, attach `InMemoryAiMetricsListener`.
It counts lifecycle attempts, terminal statuses, models, durations, token usage, retry-budget
exhaustions, circuit-breaker transitions, logical-call outcomes, and actual concurrency queue waits
from the same safe event payloads.

```java
InMemoryAiMetricsListener metrics = InMemoryAiMetricsListener.create();

AiChatClient measuredClient = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .eventListener(metrics)
    .build();

measuredClient.chat(ChatRequest.builder()
    .message(ChatMessage.user("Give me one production-readiness check."))
    .build());

AiMetricsSnapshot snapshot = metrics.snapshot();
System.out.printf(
    "attempts=%s retryBudgetExhaustions=%s circuitTransitions=%s logicalCalls=%s queuedCalls=%s%n",
    snapshot.startedCount(),
    snapshot.retryBudgetExhaustedCount(),
    snapshot.circuitBreakerTransitionCount(),
    snapshot.logicalCallCount(),
    snapshot.queuedLogicalCallCount());
```

Applications that already use Micrometer can add the optional bridge module and register the same
safe lifecycle fields as Micrometer meters. The bridge intentionally avoids high-cardinality and
sensitive tags such as provider paths, base URLs, prompts, outputs, tool arguments, raw bodies, and
diagnostic messages.

The bridge records `ai.sdk.calls.duration` once per logical call and
`ai.sdk.calls.queue.duration` only for calls that actually waited for a concurrency slot. Both use
only bounded `operation`, `stream`, and `outcome` tags; the queue timer count can therefore be used
as a saturation signal without a live, racy queue-depth gauge. Retry-budget pressure increments
`ai.sdk.retries.budget.exhausted` with only operation, stream, and optional status tags. Circuit
state changes increment `ai.sdk.circuit.breaker.transitions` with bounded previous-state,
current-state, and reason tags.

```xml
<dependency>
    <groupId>io.wangrollin.ai</groupId>
    <artifactId>ai-java-sdk-micrometer</artifactId>
    <version>0.2.0</version>
</dependency>
```

```java
import io.micrometer.core.instrument.MeterRegistry;
import io.wangrollin.ai.micrometer.MicrometerAiEventListener;

MeterRegistry registry = // obtain from your application runtime

AiChatClient micrometerClient = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .eventListener(MicrometerAiEventListener.create(registry))
    .build();
```

Applications that already export OpenTelemetry traces can add the optional bridge module. The
listener creates request-attempt spans plus one `ai.sdk.call.*` end-to-end span from the same safe
lifecycle fields and avoids prompts, outputs, API keys, raw bodies, provider paths, base URLs,
models, and diagnostic messages on logical-call spans by default. A suppressed retry creates an
instantaneous `ai.sdk.retry.budget.exhausted` pressure span with the same bounded fields. Each circuit
transition creates an instantaneous `ai.sdk.circuit.breaker.transition` span containing only enums.

```xml
<dependency>
    <groupId>io.wangrollin.ai</groupId>
    <artifactId>ai-java-sdk-opentelemetry</artifactId>
    <version>0.2.0</version>
</dependency>
```

```java
import io.opentelemetry.api.OpenTelemetry;
import io.wangrollin.ai.opentelemetry.OpenTelemetryAiEventListener;

OpenTelemetry openTelemetry = // obtain from your application runtime

AiChatClient tracedClient = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .eventListener(OpenTelemetryAiEventListener.create(openTelemetry))
    .build();
```

When troubleshooting provider wire-shape problems, opt in to redacted payload diagnostics. This is
separate from safe lifecycle events and is disabled by default. The default redaction policy hides
message content, tool arguments, provider error messages, and credential-like fields before anything
is logged.

```java
AiChatClient diagnosticClient = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .payloadDiagnosticsListener(LoggingAiPayloadDiagnosticsListener.create())
    .build();
```

Use payload diagnostics only in controlled environments with appropriate log retention and access
controls. Successful streaming responses are not buffered for diagnostics; only the redacted request
payload and stream metadata are emitted.

Provider HTTP failures are surfaced as `AiException`. When an OpenAI-compatible error body is available, the exception includes the HTTP status code and structured provider details:

```java
try {
    client.chat(ChatRequest.builder()
        .message(ChatMessage.user("Hello"))
        .build());
} catch (AiException e) {
    if (e.statusCode() != null && e.statusCode() == 429) {
        // Apply application-level rate-limit handling or backoff here.
    }
    if (e.error() != null) {
        System.err.println(e.error().code());
    }
}
```

For incremental output, consume a `ChatStream` with try-with-resources:

```java
try (ChatStream stream = client.stream(ChatRequest.builder()
    .message(ChatMessage.user("Tell me a short story"))
    .build())) {
    for (ChatDelta delta : stream) {
        System.out.print(delta.text());
    }
}
```

Retries are disabled by default. Use `RetryPolicy.defaultPolicy()` to retry transient `429`, `500`, `502`, `503`, and `504` responses up to three total attempts, or build a custom policy:

```java
AiClient client = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .retryPolicy(RetryPolicy.builder()
        .maxAttempts(3)
        .initialDelay(Duration.ofMillis(200))
        .maxDelay(Duration.ofSeconds(2))
        .respectRetryAfter(true)
        .maxRetryAfter(Duration.ofSeconds(60))
        .jitterFactor(0.25)
        .retryBudgetCapacity(32)
        .build())
    .build();
```

Streaming requests only retry failures that happen before a successful response stream is returned. Once stream consumption begins, malformed events or read failures are surfaced to the caller without replaying the request.

When enabled, retryable responses honor a standard `Retry-After` header up to the configured
`maxRetryAfter` cap. Local exponential backoff can use proportional jitter (`0.0` keeps the
delay deterministic and `1.0` enables full jitter); provider-directed delays are not jittered.
Retry scheduling is exposed through the safe `AiEventListener` lifecycle without including raw
headers or response bodies.

`retryBudgetCapacity` optionally bounds retries across every Chat, Responses, and Embeddings call
that shares the client. Each scheduled retry consumes one token; every 2xx response restores one
token up to the configured capacity. When no token remains, the SDK returns the retryable response
or throws the current transport failure without scheduling another attempt. It also emits one
`AiRetryBudgetExhaustedEvent` containing only operation, stream flag, failed attempt, and optional
status code. Logging, in-memory metrics, Micrometer, and OpenTelemetry consume that event without
exporting model, URL, path, configured capacity, remaining token count, or client name. Omit the
setting to preserve the existing unlimited budget, or set it to zero to suppress all retries while
retaining the rest of the policy configuration. The budget is local and in-memory; it complements,
rather than replaces, provider quotas and application-level admission control.

## Call Cancellation and Stream Timeouts

The client-level `timeout` limits each individual HTTP attempt. Use `AiCallOptions.totalTimeout(...)`
when one business operation needs a smaller end-to-end budget across request preparation, every
retry and retry delay, response parsing, and lazy stream consumption. Add an application-owned
`AiCancellationToken` when request disconnects, job shutdown, or another local signal should stop
the same work immediately. For streaming calls, `streamIdleTimeout(...)` independently bounds each
blocked provider-body read after the response opens.

```java
AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
AiCallOptions options = AiCallOptions.builder()
    .totalTimeout(Duration.ofSeconds(45))
    .streamIdleTimeout(Duration.ofSeconds(10))
    .cancellationToken(cancellation.token())
    .build();

// The HTTP or job adapter that owns the work may call cancellation.cancel().
try (ChatStream stream = client.stream(ChatRequest.builder()
    .message(ChatMessage.user("Write a concise deployment checklist"))
    .build(), options)) {
    for (ChatDelta delta : stream) {
        System.out.print(delta.text());
    }
} catch (AiCallCancelledException
        | AiDeadlineExceededException
        | AiStreamIdleTimeoutException stopped) {
    System.err.println(stopped.getMessage());
}
```

Cancellation is thread-safe and idempotent. It cancels an in-flight HTTP future, wakes retry waits,
and closes a returned stream body. A normal `ChatStream.close()` or `ResponseStream.close()` remains
a successful caller-controlled early stop. The idle timer runs only while the caller is waiting for
the next provider bytes, so time spent processing an already delivered delta does not consume that
budget. Whichever cancellation, total deadline, or idle timeout happens first owns the failure type
and releases the response body and any concurrency slot. Existing methods without `AiCallOptions`
retain their previous behavior, and call controls are local rather than Spring Boot configuration or
provider payload fields. Existing third-party interface implementations remain compatible; their
default overloads reject non-empty controls until the implementation explicitly supports them.

## Client Concurrency Limits

Use `maxConcurrentCalls(...)` to bound the complete logical calls active on one `AiClient`. Excess
calls wait fairly before any provider request is sent; their cancellation token and total timeout
remain active while queued. One slot covers all retries, and a streaming call retains its slot until
the stream reaches end of input or is closed, so always keep streams in try-with-resources.

```java
AiClient client = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .maxConcurrentCalls(32)
    .maxQueuedCalls(64)
    .build();
```

Both active calls and waiting calls remain unbounded by default. When `maxConcurrentCalls` is set,
omitting `maxQueuedCalls` preserves the existing unlimited fair wait queue; setting it to zero
enables fail-fast admission, while a positive value bounds the backlog. A full queue throws
`AiConcurrencyRejectedException` before provider request construction and records the bounded
`CONCURRENCY_REJECTED` logical outcome without reporting queue time that was never spent waiting.

Limits are local to each client instance; they are not a provider rate limiter or a process-wide
quota shared by separately constructed clients. Queued cancellation and total deadlines still free
waiting capacity. When an event listener is configured, terminal `AiCallEvent` values expose whether
admission queued and how long it waited.

## Client Circuit Breakers

Use `circuitBreakerPolicy(...)` to stop sending first attempts while one client is experiencing a
sustained provider outage. The breaker observes only the final outcome after retries: terminal
transport failures and configured HTTP statuses count toward the threshold, while any other provider
response resets it.

```java
AiClient client = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .circuitBreakerPolicy(CircuitBreakerPolicy.builder()
        .failureThreshold(5)
        .openDuration(Duration.ofSeconds(30))
        .failureStatusCodes(Set.of(429, 500, 502, 503, 504))
        .build())
    .build();
```

The breaker is disabled when the policy is omitted. Once open, calls fail locally with
`AiCircuitOpenException` and the bounded logical-call outcome `CIRCUIT_OPEN`, without request
serialization, payload diagnostics, or an HTTP attempt. After the open interval, exactly one call
becomes a half-open probe. A qualifying failure restarts the interval; any other provider response
closes the circuit. Cancellation, deadlines, parsing failures, and local size limits do not alter
the failure sequence. State is local to one `AiClient` and is not shared across application instances.

A configured `AiEventListener` receives `AiCircuitBreakerEvent` for `CLOSED -> OPEN`,
`OPEN -> HALF_OPEN`, and probe completion or abandonment. Events contain only the previous state,
current state, and a bounded reason; they intentionally omit the client name, operation, model,
endpoint, threshold, status, and exception. Logging, in-memory metrics, Micrometer, and OpenTelemetry
consume these transitions as historical signals. The SDK does not expose a racy live-state query API.

## Request Body Limits

Chat, Responses, and Embeddings adapters serialize provider JSON before an HTTP request is built.
`AiClient` limits that UTF-8 body to 16 MiB by default so an accidental large embedding batch, data
URL, prompt, or tool definition is not copied into a transport publisher or uploaded:

```java
AiClient client = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .maxRequestBytes(8 * 1024 * 1024)
    .build();
```

The exact encoded length is counted without first allocating another byte array. An oversized body
raises `AiRequestTooLargeException` before an HTTP attempt or payload diagnostic and exposes only the
configured and observed byte counts. The limit applies after adapter serialization, so it bounds the
transport copy and upload rather than the application-owned input objects or the adapter's initial
JSON string allocation.

## Buffered Response Limits

Chat, Responses, and Embeddings calls buffer JSON before parsing it. To prevent a malformed success
or error response from growing heap use without bound, `AiClient` caps those bodies at 16 MiB by
default. Configure a different positive byte limit when a legitimate embedding batch or model output
needs more or less headroom:

```java
AiClient client = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .maxBufferedResponseBytes(8 * 1024 * 1024)
    .build();
```

An oversized body is cancelled or closed as soon as its declared or observed byte count exceeds the
limit and raises `AiResponseTooLargeException`. The exception contains only the HTTP status and byte
counts, never response content. Successful event streams remain incremental and are not subject to a
whole-stream byte cap; HTTP error bodies encountered while opening a stream are bounded.

## Streaming Event Limits

Successful Chat, Responses, and Anthropic streams are incremental, but one malformed SSE event could
otherwise grow without bound before it reaches the JSON parser. `AiClient` therefore limits each
event to 1 MiB by default, counting raw SSE field bytes before decoding them into Java strings:

```java
AiClient client = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .maxStreamEventBytes(2 * 1024 * 1024)
    .build();
```

The count resets at every SSE blank-line boundary, so many valid events can exceed the limit in
aggregate without imposing a total output quota. An oversized event closes the response body and
raises `AiStreamEventTooLargeException` containing only the configured and observed byte counts,
never generated text, tool arguments, or other event content.

## Responses API

The SDK also includes an OpenAI-compatible Responses API client for text output. It reuses the same
timeouts, retry policy, safe lifecycle events, metrics listener, and redacted payload diagnostics as
chat completions.

```java
AiResponseClient responseClient = AiClient.builder()
    .apiKey(System.getenv("OPENAI_API_KEY"))
    .baseUrl(System.getenv("OPENAI_BASE_URL"))
    .defaultModel("gpt-4.1-mini")
    .build();

ResponseResult result = responseClient.respond(ResponseRequest.builder()
    .instructions("Answer with concise engineering guidance.")
    .input("How should I prepare an AI SDK for production?")
    .build());

System.out.println(result.text());
```

Structured JSON output can be requested through the Responses API `text.format` field. The SDK
validates JSON Schema text before sending it and still returns the provider output as
`ResponseResult.text()` so application code can parse it into its own domain type.

```java
ResponseResult structured = responseClient.respond(ResponseRequest.builder()
    .input("Summarize this launch risk in one JSON object.")
    .textFormat(ResponseTextFormat.jsonSchema("risk_summary", """
        {
          "type": "object",
          "properties": {
            "risk": { "type": "string", "enum": ["low", "medium", "high"] },
            "summary": { "type": "string" }
          },
          "required": ["risk", "summary"],
          "additionalProperties": false
        }
        """))
    .build());
```

For streaming output, consume `ResponseStream` with try-with-resources:

```java
try (ResponseStream stream = responseClient.streamResponse(ResponseRequest.builder()
    .input("Give me two short rollout checks.")
    .build())) {
    for (ResponseDelta delta : stream) {
        System.out.print(delta.text());
    }
}
```

Responses API requests can also send typed input messages that combine text with image references.
The SDK passes image URLs, data URLs, or provider file ids through to the OpenAI-compatible adapter;
applications remain responsible for hosting images, creating data URLs, or uploading files when a
provider-specific file workflow is required.

```java
ResponseResult imageSummary = responseClient.respond(ResponseRequest.builder()
    .inputMessage(ResponseInputMessage.user(
        ResponseInputPart.text("Describe the operational risk visible in this image."),
        ResponseInputPart.imageUrl(
            "https://example.com/dashboard.png",
            ResponseInputPart.ImageDetail.LOW)))
    .build());

System.out.println(imageSummary.text());
```

For a previously uploaded provider file id, use `ResponseInputPart.imageFileId("file_...")`.
When a provider supports Responses API background execution, the SDK can pass that request flag
through without introducing a provider-specific polling abstraction:

```java
ResponseResult backgroundResult = responseClient.respond(ResponseRequest.builder()
    .input("Prepare a concise incident review draft.")
    .background(true)
    .build());

System.out.println(backgroundResult.id());
```

Responses API function tools use the same SDK boundary as chat tools: the SDK sends tool definitions
and returns requested function calls, while the application owns trusted execution and result
validation. Send the tool result back with the provider `call_id` and the previous response id:

```java
ResponseResult toolPlanning = responseClient.respond(ResponseRequest.builder()
    .input("What is the weather in Shanghai?")
    .tool(ResponseTool.function("lookup_weather", "Look up current weather by city.", """
        {
          "type": "object",
          "properties": {
            "city": { "type": "string" }
          },
          "required": ["city"],
          "additionalProperties": false
        }
        """))
    .build());

for (ResponseToolCall toolCall : toolPlanning.toolCalls()) {
    if ("lookup_weather".equals(toolCall.name())) {
        ResponseResult finalResult = responseClient.respond(ResponseRequest.builder()
            .previousResponseId(toolPlanning.id())
            .functionCallOutput(toolCall.callId(), "{\"temperatureCelsius\":21}")
            .build());
        System.out.println(finalResult.text());
    }
}
```

Advanced provider features such as stored conversation management are left for later milestones.

## Provider Compatibility

`AiProviderPreset` provides protocol selection and documented base URL references for common model
services. Applications still provide API keys, endpoint URLs, and model names through
environment-backed configuration so proxies, gateways, and regional endpoints are explicit.

```java
AiChatClient client = AiClient.builder()
    .apiKey(System.getenv("DEEPSEEK_API_KEY"))
    .baseUrl(System.getenv("DEEPSEEK_BASE_URL"))
    .providerPreset(AiProviderPreset.DEEPSEEK)
    .defaultModel("deepseek-chat")
    .build();
```

| Preset | Base URL | Initial support |
| --- | --- | --- |
| `OPENAI` | `https://api.openai.com/v1` | Chat Completions and Responses API |
| `DEEPSEEK` | `https://api.deepseek.com` | OpenAI-compatible Chat Completions |
| `QWEN` | `https://dashscope.aliyuncs.com/compatible-mode/v1` | OpenAI-compatible Chat Completions |
| `MOONSHOT` | `https://api.moonshot.cn/v1` | OpenAI-compatible Chat Completions |
| `ZHIPU` | `https://open.bigmodel.cn/api/paas/v4` | OpenAI-compatible Chat Completions |
| `OPENROUTER` | `https://openrouter.ai/api/v1` | OpenAI-compatible Chat Completions |
| `ANTHROPIC` | `https://api.anthropic.com/v1` | Claude Messages API chat and streaming text |

For OpenAI-compatible non-OpenAI services, the first compatibility target is chat, streaming chat,
tool calling, and JSON output hints through the chat completions protocol. The SDK's Responses API
client remains available, but providers that do not implement `/responses` may reject those calls.
For Anthropic, use `chat(...)` or `stream(...)`; `respond(...)` and `streamResponse(...)` fail fast
because Claude Messages is not the OpenAI Responses API.

```java
AiChatClient claude = AiClient.builder()
    .apiKey(System.getenv("ANTHROPIC_API_KEY"))
    .baseUrl(System.getenv("ANTHROPIC_BASE_URL"))
    .providerPreset(AiProviderPreset.ANTHROPIC)
    .defaultModel("claude-sonnet-4-20250514")
    .build();
```

Use `baseUrl(...)` or `ai.sdk.base-url` for every runtime client. Preset base URLs are reference
values that can be copied into environment-specific configuration, not implicit runtime defaults.

## Spring Boot Starter

Spring Boot applications can add the starter module to get configuration binding and dependency
injection for the default SDK client:

```xml
<dependency>
    <groupId>io.wangrollin.ai</groupId>
    <artifactId>ai-java-sdk-spring-boot-starter</artifactId>
    <version>0.2.0</version>
</dependency>
```

Configure the provider through external application properties or environment-backed configuration.
Do not commit real API keys to source control.

```properties
ai.sdk.api-key=${OPENAI_API_KEY}
ai.sdk.model=gpt-4.1-mini
ai.sdk.embedding-model=text-embedding-3-small
ai.sdk.provider=openai-compatible
ai.sdk.provider-preset=openai
ai.sdk.base-url=${OPENAI_BASE_URL}
ai.sdk.timeout=30s
ai.sdk.max-request-bytes=16777216
ai.sdk.max-buffered-response-bytes=16777216
ai.sdk.max-stream-event-bytes=1048576
ai.sdk.max-concurrent-calls=32
ai.sdk.max-queued-calls=64
ai.sdk.retry.enabled=true
ai.sdk.retry.max-attempts=3
ai.sdk.retry.initial-delay=200ms
ai.sdk.retry.max-delay=2s
ai.sdk.retry.respect-retry-after=true
ai.sdk.retry.max-retry-after=60s
ai.sdk.retry.jitter-factor=0.0
ai.sdk.retry.budget-capacity=32
ai.sdk.retry.status-codes=429,500,502,503,504
ai.sdk.circuit-breaker.enabled=true
ai.sdk.circuit-breaker.failure-threshold=5
ai.sdk.circuit-breaker.open-duration=30s
ai.sdk.circuit-breaker.failure-status-codes=429,500,502,503,504
```

The starter creates one default `AiClient` bean when the application has not already defined an
`AiClient`, `AiChatClient`, `AiResponseClient`, or `AiEmbeddingClient`. Since `AiClient` implements
all three narrow interfaces,
application services can depend on the narrow contract they need:

```java
import io.wangrollin.ai.client.AiChatClient;
import org.springframework.stereotype.Service;

@Service
class AssistantService {
    private final AiChatClient client;

    AssistantService(AiChatClient client) {
        this.client = client;
    }
}
```

If the application defines `AiEventListener`, `AiPayloadDiagnosticsListener`, `AiRedactionPolicy`,
or `java.net.http.HttpClient` beans, the starter passes them into the SDK builder. Retry remains
disabled unless `ai.sdk.retry.enabled=true` is set, matching the core SDK default behavior. Omit
`ai.sdk.retry.budget-capacity` to preserve the unlimited retry budget; when configured, it must be
non-negative and is owned independently by the default client. Omit
`ai.sdk.circuit-breaker.enabled` or leave it false to preserve circuit-free behavior. When enabled,
the threshold and open duration must be positive; omission of its status list uses the core defaults.
Omit
`ai.sdk.max-concurrent-calls` to preserve unbounded concurrency. `ai.sdk.max-queued-calls` requires
an active-call limit; omit it for unlimited waiting or set it to zero for fail-fast admission.
`ai.sdk.max-request-bytes` defaults independently to 16 MiB and must remain positive.
`ai.sdk.max-buffered-response-bytes` defaults independently to 16 MiB and must remain positive.
`ai.sdk.max-stream-event-bytes` likewise defaults independently to 1 MiB and limits each successful
SSE event rather than the complete stream.
`ai.sdk.provider` defaults to `openai-compatible`, so applications can omit it until they need to
make provider protocol selection explicit across environments. `ai.sdk.provider-preset` defaults to
`openai`; use `ai.sdk.provider=anthropic` and `ai.sdk.provider-preset=anthropic` for Claude. Always
set `ai.sdk.base-url`; presets expose reference endpoints but do not bind the runtime client to one.

### Named Clients

Applications that use separate provider accounts or endpoints can configure additional clients
under `ai.sdk.clients.<name>`. Each named client is fully independent and must provide its own
credentials, base URL, and model. Timeout, retry, request, buffered-response, stream-event, and
concurrency-limit settings use their normal SDK defaults when omitted, but never inherit overrides
from the default client.

```properties
ai.sdk.clients.embeddings.api-key=${EMBEDDING_API_KEY}
ai.sdk.clients.embeddings.base-url=${EMBEDDING_BASE_URL}
ai.sdk.clients.embeddings.model=text-embedding-3-small
ai.sdk.clients.embeddings.embedding-model=text-embedding-3-small
ai.sdk.clients.embeddings.provider=openai-compatible
ai.sdk.clients.embeddings.provider-preset=openai
ai.sdk.clients.embeddings.timeout=30s
ai.sdk.clients.embeddings.max-request-bytes=16777216
ai.sdk.clients.embeddings.max-buffered-response-bytes=16777216
ai.sdk.clients.embeddings.max-stream-event-bytes=1048576
ai.sdk.clients.embeddings.max-concurrent-calls=8
ai.sdk.clients.embeddings.max-queued-calls=16
ai.sdk.clients.embeddings.retry.enabled=true
ai.sdk.clients.embeddings.retry.max-attempts=3
ai.sdk.clients.embeddings.retry.budget-capacity=8
ai.sdk.clients.embeddings.circuit-breaker.enabled=true
ai.sdk.clients.embeddings.circuit-breaker.failure-threshold=5
ai.sdk.clients.embeddings.circuit-breaker.open-duration=30s
```

Each named client owns its own retry budget and circuit state; tokens, successful-response
replenishment, failure sequences, and recovery probes never cross client boundaries.

The starter exposes an immutable `AiClientRegistry`. The existing client is registered as
`default`; additional names use lowercase kebab-case and are selected explicitly at an
application-owned wiring boundary:

```java
import io.wangrollin.ai.client.AiEmbeddingClient;
import io.wangrollin.ai.spring.autoconfigure.AiClientRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class RetrievalClientConfiguration {
    @Bean
    AiEmbeddingClient retrievalEmbeddingClient(AiClientRegistry clients) {
        return clients.get("embeddings");
    }
}
```

Named clients share the application's optional `HttpClient`, lifecycle listener, payload diagnostics,
and redaction-policy beans. Lifecycle events remain aggregated in this release and do not add the
registry name as a metrics or tracing dimension. The in-memory RAG example uses this pattern to keep
generation on the default client while routing Embeddings through an independently configured client.

### Actuator Visibility

Applications that also use Spring Boot Actuator can expose a metadata-safe SDK summary. Add the
Actuator starter and explicitly include the `aisdk` endpoint in the application's management
exposure policy:

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
```

```properties
management.endpoints.web.exposure.include=health,aisdk
```

`GET /actuator/aisdk` reports the SDK version, configured provider protocol and preset, the local
adapter's capability set, whether retries are enabled, and the same safe metadata for named clients.
It deliberately omits API keys, base URLs, model names, timeouts, prompts, responses, and payloads.
The capability set describes SDK support rather than live verification for a particular provider or model; consult
[`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md) before relying on a preset in production.

The endpoint does not send a provider request and is not a health indicator. Applications that
need remote availability checks should own their probe frequency, cost, timeout, and failure policy.
It is registered only for the default client created by the starter and backs off with the rest of
the auto-configuration when an application supplies its own client.

## Testing Support

Application code can depend on the `AiChatClient`, `AiResponseClient`, or `AiEmbeddingClient`
interfaces and use `FakeAiClient` in unit tests. The fake is fully in-memory: it does not require an
API key, never opens a network connection, and can assert each request when it occurs as well as
recording immutable request histories for later inspection.

For focused application-test patterns covering structured-output assertions, tool-call fixtures,
scripted fallback, and stream-consumption failures, see [`docs/TESTING.md`](docs/TESTING.md).

```java
import io.wangrollin.ai.client.AiChatClient;
import io.wangrollin.ai.client.AiResponseClient;
import io.wangrollin.ai.chat.ChatDelta;
import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.response.ResponseRequest;
import io.wangrollin.ai.testing.FakeAiClient;

FakeAiClient fake = FakeAiClient.builder()
    .chatResponse(
        request -> {
            if (!"Hello".equals(request.messages().get(0).content())) {
                throw new AssertionError("Unexpected chat prompt");
            }
        },
        "Test response")
    .streamDeltas(
        new ChatDelta("Hel", null),
        new ChatDelta("lo", "stop"))
    .responseResult("Responses test result")
    .build();
AiChatClient client = fake;
AiResponseClient responseClient = fake;

String text = client.chat(ChatRequest.builder()
    .message(ChatMessage.user("Hello"))
    .build()).text();

String responseText = responseClient.respond(ResponseRequest.builder()
    .input("Hello")
    .build()).text();

fake.verifyComplete();
```

`FakeAiClient` can also be configured with failures through `chatFailure(...)`, `streamFailure(...)`, `streamMalformedEvent(...)`, `responseFailure(...)`, `responseStreamFailure(...)`, and `responseStreamMalformedEvent(...)`, which is useful for testing retry wrappers, fallback behavior, and stream-consumption error handling in application code without calling a real provider.

The fake implements the `AiCallOptions` overloads and rejects an already-cancelled call before it
records the request or consumes its configured outcome. Fake outcomes resolve immediately, so the
fake does not add artificial sleeps to simulate a mid-call deadline.

Every result and failure method has a request-assertion overload that accepts a standard Java
`Consumer`. Tests can use JUnit, AssertJ, or their existing assertion library inside that callback.
The optional `verifyComplete()` call fails with the remaining outcome counts when an expected Chat,
Responses, streaming, or Embeddings interaction never occurred.

Run the test suite with:

```shell
mvn test
```

The HTTP client tests start a local in-process HTTP server on an ephemeral port. In locked-down
sandboxes, the test command may need permission to bind a local port even though it does not call
an external AI provider.

## Examples

Small, compilable examples live in `core/src/examples/java/io/wangrollin/ai/examples`:

- `BasicChatExample` sends a synchronous chat request.
- `StreamingChatExample` consumes incremental streaming deltas.
- `CallControlExample` applies cancellation, end-to-end timeout, and blocked-read idle timeout to a stream.
- `ResponsesExample` sends text, structured-output, image-input, and streaming Responses API requests.
- `ToolCallingExample` shows provider tool-call plumbing while application code executes the tool.
- `MetricsListenerExample` collects safe request metrics from lifecycle events.
- `PayloadDiagnosticsExample` enables opt-in redacted payload diagnostics.
- `FakeAiClientExample` demonstrates in-memory test usage without API keys or sockets.
- `examples/knowledge-base-pgvector` demonstrates durable pgvector-backed retrieval while keeping
  vector-store policy outside the reusable SDK modules.

The adoption-focused Spring Boot example in `examples/support-ticket-triage` exposes a synchronous
`POST /support-tickets/triage` endpoint and an asynchronous job API:

```text
POST /support-tickets/triage-jobs
GET  /support-tickets/triage-jobs/{jobId}
```

Submission returns `202 Accepted` and a polling location. The runnable example uses a bounded,
process-local queue configured with `triage.jobs.capacity` and `triage.jobs.poll-delay-ms`; terminal
records are evicted oldest-first when capacity is needed. This adapter is deliberately non-durable.
Production applications should replace the queue and job state with their broker, persistence,
idempotency, redelivery, and dead-letter policies while reusing the same triage service boundary.

The networked examples read `OPENAI_API_KEY` and `OPENAI_BASE_URL` from the environment at runtime.
Do not hard-code API keys, prompts containing private data, provider response bodies, or other
sensitive values in the repository.

## Release Distribution

Releases are published through GitHub Releases with the main, sources, and javadoc jars for the
core, Spring Boot starter, Micrometer, and OpenTelemetry modules. The example application remains a
source-only reactor module and is not uploaded as a release asset. Before publishing a release, run:

```shell
mvn verify
git status --short
```

GitHub tokens and other publishing credentials must remain in the publisher's local environment or
CI secrets store; they must never be committed to this repository. The project is not currently
published to Maven Central or another public Maven repository.

## License

This project is licensed under the Apache License 2.0.
