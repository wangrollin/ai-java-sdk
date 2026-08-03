# Testing AI-Integrated Application Code

`FakeAiClient` lets application tests exercise the SDK's `AiChatClient`, `AiResponseClient`, and
`AiEmbeddingClient`
contracts without API keys, network access, or provider availability. Configure outcomes in expected
call order, pass the fake through the narrow client interface used by the application, and assert
requests either when each call occurs or through the immutable histories recorded afterward.

The examples below use JUnit 5. A compilable framework-neutral version lives in
`core/src/examples/java/io/wangrollin/ai/examples/FakeAiClientExample.java` and is checked by the
normal Maven build.

## Verify Strict Interactions

Every result and failure method has an overload whose first argument is a `Consumer` for the matching
request type. The callback runs after the request is recorded and before the configured result or
failure is returned, so ordinary JUnit or AssertJ assertions produce familiar failure messages at
the incorrect interaction.

```java
FakeAiClient fake = FakeAiClient.builder()
    .chatResponse(request -> {
        assertEquals("test-model", request.model());
        assertEquals("Summarize the incident.", request.messages().get(0).content());
    }, "synthetic summary")
    .embeddingVector(request -> {
        assertEquals(List.of("document one", "document two"), request.inputs());
    }, 0.1, 0.2, 0.3)
    .build();

applicationUsing(fake).run();
fake.verifyComplete();
```

Request assertions catch unexpected fields or call order immediately. `verifyComplete()` covers the
opposite failure mode: it raises `AssertionError` with the remaining outcome counts when application
code skips a configured Chat, Responses, streaming, or Embeddings interaction. The check is explicit
and optional, so existing tests can continue using the fake as a simple stub.

## Assert Embedding Batches and Retrieval Inputs

Embedding workflows use the same ordered-outcome model. Configure a complete batch with
`embeddingResult(...)` or a convenient single vector with `embeddingVector(...)`, then inspect
`embeddingRequests()` to verify document batching, model selection, dimensions, and query inputs.

```java
FakeAiClient fake = FakeAiClient.builder()
    .embeddingVector(0.1, 0.2, 0.3)
    .build();

fake.embed(EmbeddingRequest.builder()
    .model("text-embedding-test")
    .input("synthetic document")
    .build());

assertEquals("text-embedding-test", fake.embeddingRequests().get(0).model());
```

The compiled `examples/knowledge-base-rag` module demonstrates batch indexing, query embedding,
cosine retrieval, and grounded prompt assertions without a provider account or vector database.

## Assert Prompt Assembly and Structured Output

Test the request produced by the application rather than only checking the returned model text. This
catches prompt regressions, dropped schema hints, and accidental model overrides without coupling the
test to provider JSON.

```java
ChatResponseFormat format = ChatResponseFormat.jsonSchema("ticket_triage", schemaJson);
FakeAiClient fake = FakeAiClient.builder()
    .chatResponse(request -> {
        assertEquals(format, request.responseFormat());
        assertEquals("The invoice export is failing.", request.messages().get(1).content());
    }, "{\"queue\":\"billing\"}")
    .build();

serviceUsing(fake).triage("The invoice export is failing.");
fake.verifyComplete();
```

For Spring Boot service and controller examples, see the tests under
`examples/support-ticket-triage/src/test`.

## Return Tool Calls Without Executing Real Tools

The fake returns a complete `ChatResponse`, so an application can test its trusted tool dispatcher
independently from the provider. Tool execution remains application-owned; the SDK only transports
definitions, calls, and tool-result messages.

```java
ChatToolCall call = new ChatToolCall(
    "call-1", "lookup_account", "{\"accountId\":\"account-42\"}");
FakeAiClient fake = FakeAiClient.builder()
    .chatResponse(new ChatResponse("", null, null, "tool_calls", null, List.of(call)))
    .build();

ChatResponse response = fake.chat(requestAdvertisingLookupAccount);

assertEquals(List.of(call), response.toolCalls());
assertEquals("lookup_account", fake.requests().get(0).tools().get(0).name());
```

Use fixed, synthetic arguments in repository tests. Do not copy real customer prompts, model output,
credentials, or production payloads into fixtures.

## Script Failures and Application Fallback

Outcomes are consumed in configuration order. This makes retries and fallback owned by application
code deterministic without teaching the fake provider-specific retry behavior.

```java
FakeAiClient fake = FakeAiClient.builder()
    .chatFailure(new AiException("primary model unavailable"))
    .chatResponse("fallback response")
    .build();

String result = applicationFallbackUsing(fake).generate(request);

assertEquals("fallback response", result);
assertEquals(2, fake.requests().size());
```

Use `chatFailure(...)` and `responseFailure(...)` for synchronous calls. Use `streamFailure(...)` and
`responseStreamFailure(...)` when the application must handle a failure before a response stream is
returned.

## Verify Cancellation Propagation

`FakeAiClient` implements the `AiCallOptions` overloads. An already-cancelled token fails before the
fake records a request or consumes an outcome, which lets an application test that cancellation is
forwarded through its service boundary without adding timing-dependent sleeps.

```java
FakeAiClient fake = FakeAiClient.builder()
    .chatResponse("unused until an active call")
    .build();
AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
cancellation.cancel();
AiCallOptions options = AiCallOptions.builder()
    .cancellationToken(cancellation.token())
    .build();

assertThrows(AiCallCancelledException.class, () -> fake.chat(request, options));
assertTrue(fake.requests().isEmpty());
assertThrows(AssertionError.class, fake::verifyComplete);
```

Fake outcomes are deliberately immediate, so a positive `totalTimeout` does not manufacture a fake
delay or consume scheduler time. Fake streams are also in-memory fixtures rather than provider body
reads, so `streamIdleTimeout` does not invent a stall. Use application-owned synchronization or the
SDK transport tests when behavior during an in-flight cancellation or blocked stream read must be
exercised.

## Test Stream Consumption Failures

Opening a stream and consuming it are separate failure points. Malformed-event outcomes return a
stream successfully and raise `AiException` only when application code starts iteration.

```java
FakeAiClient fake = FakeAiClient.builder()
    .streamMalformedEvent("{\"choices\":[")
    .build();

try (ChatStream stream = fake.stream(request)) {
    AiException failure = assertThrows(AiException.class, () -> stream.iterator().hasNext());
    assertEquals("Failed to parse chat stream event", failure.getMessage());
}
```

The corresponding Responses API helpers are `responseStreamMalformedEvent(...)` and
`responseStreamDeltas(...)`. Always close streams with try-with-resources so tests exercise the same
resource lifecycle expected in production code.

## Verification

Run the focused fake-client tests with:

```shell
mvn -q -pl core -Dtest=FakeAiClientTest test
```

Run the complete project verification with:

```shell
mvn verify
```

Run the same tests and compiled examples against Spring Boot 3.5 with:

```shell
mvn -Pspring-boot-3 verify
```

This profile verifies Spring Boot 3.5.16 with Spring Framework 6.2.19. The default build remains on
Spring Boot 4, and CI runs both dependency lines.

Some core transport tests bind an in-process HTTP server to an ephemeral local port. Restricted
sandboxes may require permission for that local bind even though no external AI provider is called.
