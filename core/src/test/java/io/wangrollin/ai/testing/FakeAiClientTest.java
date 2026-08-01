package io.wangrollin.ai.testing;

import io.wangrollin.ai.chat.ChatDelta;
import io.wangrollin.ai.chat.ChatMessage;
import io.wangrollin.ai.chat.ChatRequest;
import io.wangrollin.ai.chat.ChatResponse;
import io.wangrollin.ai.chat.ChatResponseFormat;
import io.wangrollin.ai.chat.ChatStream;
import io.wangrollin.ai.chat.ChatTool;
import io.wangrollin.ai.chat.ChatToolCall;
import io.wangrollin.ai.client.AiCallOptions;
import io.wangrollin.ai.client.AiCancellationTokenSource;
import io.wangrollin.ai.error.AiCallCancelledException;
import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.embedding.Embedding;
import io.wangrollin.ai.embedding.EmbeddingRequest;
import io.wangrollin.ai.embedding.EmbeddingResult;
import io.wangrollin.ai.response.ResponseDelta;
import io.wangrollin.ai.response.ResponseRequest;
import io.wangrollin.ai.response.ResponseResult;
import io.wangrollin.ai.response.ResponseStream;
import io.wangrollin.ai.response.ResponseTextFormat;
import io.wangrollin.ai.response.ResponseUsage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FakeAiClientTest {
    @Test
    void preCancelledCallDoesNotRecordRequestOrConsumeOutcome() {
        FakeAiClient client = FakeAiClient.builder().chatResponse("available").build();
        AiCancellationTokenSource cancellation = new AiCancellationTokenSource();
        cancellation.cancel();
        AiCallOptions options = AiCallOptions.builder()
                .cancellationToken(cancellation.token())
                .build();

        assertThrows(AiCallCancelledException.class, () ->
                client.chat(chatRequest("cancelled"), options));
        assertEquals(List.of(), client.requests());
        assertThrows(AssertionError.class, client::verifyComplete);

        assertEquals("available", client.chat(chatRequest("active")).text());
        assertDoesNotThrow(client::verifyComplete);
    }

    @Test
    void runsStrictRequestAssertionsForEveryOperationKind() {
        FakeAiClient client = FakeAiClient.builder()
                .chatResponse(
                        request -> assertEquals("chat", request.messages().get(0).content()),
                        "chat response")
                .streamDeltas(
                        request -> assertEquals("chat stream", request.messages().get(0).content()),
                        new ChatDelta("streamed", "stop"))
                .responseResult(
                        request -> assertEquals("response", request.input()),
                        "response result")
                .responseStreamDeltas(
                        request -> assertEquals("response stream", request.input()),
                        new ResponseDelta("streamed", false),
                        new ResponseDelta("", true))
                .embeddingVector(
                        request -> assertEquals(List.of("embedding"), request.inputs()),
                        0.1,
                        0.2)
                .build();

        assertEquals("chat response", client.chat(chatRequest("chat")).text());
        try (ChatStream stream = client.stream(chatRequest("chat stream"))) {
            assertEquals("streamed", stream.iterator().next().text());
        }
        assertEquals("response result", client.respond(responseRequest("response")).text());
        try (ResponseStream stream = client.streamResponse(responseRequest("response stream"))) {
            assertEquals("streamed", stream.iterator().next().text());
        }
        assertEquals(List.of(0.1, 0.2), client.embed(embeddingRequest("embedding")).embeddings().get(0).vector());

        assertDoesNotThrow(client::verifyComplete);
    }

    @Test
    void runsStrictRequestAssertionsBeforeConfiguredFailures() {
        AtomicInteger assertions = new AtomicInteger();
        FakeAiClient client = FakeAiClient.builder()
                .chatFailure(request -> assertions.incrementAndGet(), new AiException("chat failed"))
                .streamFailure(request -> assertions.incrementAndGet(), new AiException("stream failed"))
                .responseFailure(request -> assertions.incrementAndGet(), new AiException("response failed"))
                .responseStreamFailure(
                        request -> assertions.incrementAndGet(),
                        new AiException("response stream failed"))
                .embeddingFailure(request -> assertions.incrementAndGet(), new AiException("embedding failed"))
                .build();

        assertThrows(AiException.class, () -> client.chat(chatRequest("chat")));
        assertThrows(AiException.class, () -> client.stream(chatRequest("stream")));
        assertThrows(AiException.class, () -> client.respond(responseRequest("response")));
        assertThrows(AiException.class, () -> client.streamResponse(responseRequest("response stream")));
        assertThrows(AiException.class, () -> client.embed(embeddingRequest("embedding")));

        assertEquals(5, assertions.get());
        assertDoesNotThrow(client::verifyComplete);
    }

    @Test
    void strictAssertionsRunWhenMalformedStreamsAreOpened() {
        AtomicInteger assertions = new AtomicInteger();
        FakeAiClient client = FakeAiClient.builder()
                .streamMalformedEvent(request -> assertions.incrementAndGet(), "{\"choices\":[")
                .responseStreamMalformedEvent(request -> assertions.incrementAndGet(), "{\"type\":")
                .build();

        try (ChatStream stream = client.stream(chatRequest("chat"))) {
            assertEquals(1, assertions.get());
            assertThrows(AiException.class, () -> stream.iterator().hasNext());
        }
        try (ResponseStream stream = client.streamResponse(responseRequest("response"))) {
            assertEquals(2, assertions.get());
            assertThrows(AiException.class, () -> stream.iterator().hasNext());
        }

        assertDoesNotThrow(client::verifyComplete);
    }

    @Test
    void propagatesStrictRequestAssertionFailures() {
        AssertionError expected = new AssertionError("unexpected prompt");
        FakeAiClient client = FakeAiClient.builder()
                .chatResponse(request -> {
                    throw expected;
                }, "unused")
                .build();

        AssertionError actual = assertThrows(AssertionError.class, () -> client.chat(chatRequest("chat")));

        assertEquals(expected, actual);
        assertEquals(List.of("chat"), client.requests().get(0).messages().stream()
                .map(ChatMessage::content)
                .toList());
        assertDoesNotThrow(client::verifyComplete);
    }

    @Test
    void verifyCompleteReportsEveryUnconsumedOutcomeKind() {
        FakeAiClient client = FakeAiClient.builder()
                .chatResponse("one")
                .chatResponse("two")
                .streamDeltas(new ChatDelta("stream", "stop"))
                .responseResult("response")
                .responseStreamDeltas(new ResponseDelta("stream", false))
                .embeddingVector(0.1)
                .build();

        AssertionError error = assertThrows(AssertionError.class, client::verifyComplete);

        assertEquals(
                "Unconsumed fake outcomes: chat=2, chatStream=1, response=1, responseStream=1, embedding=1",
                error.getMessage());
    }

    @Test
    void rejectsNullStrictRequestAssertion() {
        NullPointerException error = assertThrows(
                NullPointerException.class,
                () -> FakeAiClient.builder().chatResponse(null, "response"));

        assertEquals("requestAssertion must not be null", error.getMessage());
    }

    @Test
    void returnsEmbeddingResultsAndRecordsRequests() {
        EmbeddingResult expected = new EmbeddingResult(
                "test-model", List.of(new Embedding(0, List.of(0.1, 0.2))), null);
        FakeAiClient client = FakeAiClient.builder().embeddingResult(expected).build();
        EmbeddingRequest request = EmbeddingRequest.builder().input("document").build();

        assertEquals(expected, client.embed(request));
        assertEquals(List.of(request), client.embeddingRequests());
    }

    @Test
    void returnsConfiguredChatResponsesInOrderAndRecordsRequests() {
        ChatToolCall toolCall = new ChatToolCall("call-1", "lookup_weather", "{\"city\":\"Shanghai\"}");
        FakeAiClient client = FakeAiClient.builder()
                .chatResponse("first")
                .chatResponse(new ChatResponse("second", "id-2", "model-2", "tool_calls", null, List.of(toolCall)))
                .build();

        ChatRequest firstRequest = ChatRequest.builder()
                .message(ChatMessage.user("First"))
                .build();
        ChatRequest secondRequest = ChatRequest.builder()
                .model("override-model")
                .message(ChatMessage.user("Second"))
                .tool(ChatTool.function("lookup_weather", "{\"type\":\"object\",\"properties\":{}}"))
                .build();

        assertEquals("first", client.chat(firstRequest).text());
        ChatResponse secondResponse = client.chat(secondRequest);

        assertEquals("second", secondResponse.text());
        assertEquals("id-2", secondResponse.id());
        assertEquals(List.of(toolCall), secondResponse.toolCalls());
        assertEquals(List.of(firstRequest, secondRequest), client.requests());
        assertEquals("lookup_weather", client.requests().get(1).tools().get(0).name());
    }

    @Test
    void recordsStructuredOutputRequestsForApplicationAssertions() {
        ChatResponseFormat format = ChatResponseFormat.jsonSchema("ticket_triage", """
                {
                  "type": "object",
                  "properties": {
                    "queue": { "type": "string" }
                  },
                  "required": ["queue"]
                }
                """);
        FakeAiClient client = FakeAiClient.builder()
                .chatResponse("{\"queue\":\"billing\"}")
                .build();

        client.chat(ChatRequest.builder()
                .message(ChatMessage.system("Return only JSON."))
                .message(ChatMessage.user("The invoice export is failing."))
                .responseFormat(format)
                .build());

        ChatRequest recorded = client.requests().get(0);
        assertEquals(format, recorded.responseFormat());
        assertEquals("The invoice export is failing.", recorded.messages().get(1).content());
    }

    @Test
    void scriptsFailureThenSuccessForApplicationFallbackTests() {
        FakeAiClient client = FakeAiClient.builder()
                .chatFailure(new AiException("primary model unavailable"))
                .chatResponse("fallback response")
                .build();
        ChatRequest request = ChatRequest.builder()
                .message(ChatMessage.user("Summarize the incident."))
                .build();

        assertThrows(AiException.class, () -> client.chat(request));
        assertEquals("fallback response", client.chat(request).text());
        assertEquals(List.of(request, request), client.requests());
    }

    @Test
    void returnsConfiguredStreamDeltas() {
        ChatToolCall toolCall = new ChatToolCall("call-1", "lookup_weather", "{\"city\"");
        FakeAiClient client = FakeAiClient.builder()
                .streamDeltas(
                        new ChatDelta("Hel", null),
                        new ChatDelta("lo", null),
                        new ChatDelta("", null, List.of(toolCall)),
                        new ChatDelta("", "stop"))
                .build();

        List<ChatDelta> deltas = new ArrayList<>();
        try (ChatStream stream = client.stream(ChatRequest.builder()
                .message(ChatMessage.user("Hello"))
                .build())) {
            for (ChatDelta delta : stream) {
                deltas.add(delta);
            }
        }

        assertEquals(List.of(
                new ChatDelta("Hel", null),
                new ChatDelta("lo", null),
                new ChatDelta("", null, List.of(toolCall)),
                new ChatDelta("", "stop")), deltas);
    }

    @Test
    void returnsConfiguredResponseResultsInOrderAndRecordsRequests() {
        ResponseResult secondResult = new ResponseResult(
                "second",
                "resp-2",
                "model-2",
                "completed",
                new ResponseUsage(2, 3, 5));
        FakeAiClient client = FakeAiClient.builder()
                .responseResult("first")
                .responseResult(secondResult)
                .build();

        ResponseRequest firstRequest = ResponseRequest.builder()
                .input("First")
                .build();
        ResponseRequest secondRequest = ResponseRequest.builder()
                .model("override-model")
                .instructions("Answer briefly.")
                .input("Second")
                .textFormat(ResponseTextFormat.jsonObject())
                .build();

        assertEquals("first", client.respond(firstRequest).text());
        ResponseResult response = client.respond(secondRequest);

        assertEquals(secondResult, response);
        assertEquals(List.of(firstRequest, secondRequest), client.responseRequests());
        assertEquals("override-model", client.responseRequests().get(1).model());
        assertEquals(ResponseTextFormat.jsonObject(), client.responseRequests().get(1).textFormat());
    }

    @Test
    void returnsConfiguredResponseStreamDeltas() {
        FakeAiClient client = FakeAiClient.builder()
                .responseStreamDeltas(
                        new ResponseDelta("Hel", false),
                        new ResponseDelta("lo", false),
                        new ResponseDelta("", true))
                .build();

        List<ResponseDelta> deltas = new ArrayList<>();
        try (ResponseStream stream = client.streamResponse(ResponseRequest.builder()
                .input("Hello")
                .build())) {
            for (ResponseDelta delta : stream) {
                deltas.add(delta);
            }
        }

        assertEquals(List.of(
                new ResponseDelta("Hel", false),
                new ResponseDelta("lo", false)), deltas);
    }

    @Test
    void propagatesConfiguredFailures() {
        AiException chatFailure = new AiException("chat failed");
        AiException streamFailure = new AiException("stream failed");
        AiException responseFailure = new AiException("response failed");
        AiException responseStreamFailure = new AiException("response stream failed");
        AiException embeddingFailure = new AiException("embedding failed");
        FakeAiClient client = FakeAiClient.builder()
                .chatFailure(chatFailure)
                .streamFailure(streamFailure)
                .responseFailure(responseFailure)
                .responseStreamFailure(responseStreamFailure)
                .embeddingFailure(embeddingFailure)
                .build();
        ChatRequest request = ChatRequest.builder()
                .message(ChatMessage.user("Hello"))
                .build();
        ResponseRequest responseRequest = ResponseRequest.builder()
                .input("Hello")
                .build();
        EmbeddingRequest embeddingRequest = EmbeddingRequest.builder().input("Hello").build();

        assertEquals(chatFailure, assertThrows(AiException.class, () -> client.chat(request)));
        assertEquals(streamFailure, assertThrows(AiException.class, () -> client.stream(request)));
        assertEquals(responseFailure, assertThrows(AiException.class, () -> client.respond(responseRequest)));
        assertEquals(
                responseStreamFailure,
                assertThrows(AiException.class, () -> client.streamResponse(responseRequest)));
        assertEquals(embeddingFailure, assertThrows(AiException.class, () -> client.embed(embeddingRequest)));
        assertEquals(List.of(request, request), client.requests());
        assertEquals(List.of(responseRequest, responseRequest), client.responseRequests());
        assertEquals(List.of(embeddingRequest), client.embeddingRequests());
    }

    @Test
    void canReturnMalformedStreamEventsForConsumerFailureTests() {
        FakeAiClient client = FakeAiClient.builder()
                .streamMalformedEvent("{\"choices\":[")
                .build();

        try (ChatStream stream = client.stream(ChatRequest.builder()
                .message(ChatMessage.user("Hello"))
                .build())) {
            AiException exception = assertThrows(AiException.class, () -> stream.iterator().hasNext());

            assertEquals("Failed to parse chat stream event", exception.getMessage());
        }
    }

    @Test
    void canReturnMalformedResponseStreamEventsForConsumerFailureTests() {
        FakeAiClient client = FakeAiClient.builder()
                .responseStreamMalformedEvent("{\"type\":")
                .build();

        try (ResponseStream stream = client.streamResponse(ResponseRequest.builder()
                .input("Hello")
                .build())) {
            AiException exception = assertThrows(AiException.class, () -> stream.iterator().hasNext());

            assertEquals("Failed to parse response stream event", exception.getMessage());
        }
    }

    @Test
    void throwsClearErrorWhenNoOutcomeIsConfigured() {
        FakeAiClient client = FakeAiClient.builder().build();
        ChatRequest request = ChatRequest.builder()
                .message(ChatMessage.user("Hello"))
                .build();

        AiException chatException = assertThrows(AiException.class, () -> client.chat(request));
        AiException streamException = assertThrows(AiException.class, () -> client.stream(request));
        ResponseRequest responseRequest = ResponseRequest.builder()
                .input("Hello")
                .build();
        AiException responseException = assertThrows(AiException.class, () -> client.respond(responseRequest));
        AiException responseStreamException = assertThrows(
                AiException.class,
                () -> client.streamResponse(responseRequest));
        AiException embeddingException = assertThrows(
                AiException.class,
                () -> client.embed(EmbeddingRequest.builder().input("Hello").build()));

        assertEquals("No fake chat response configured", chatException.getMessage());
        assertEquals("No fake stream response configured", streamException.getMessage());
        assertEquals("No fake response result configured", responseException.getMessage());
        assertEquals("No fake response stream configured", responseStreamException.getMessage());
        assertEquals("No fake embedding result configured", embeddingException.getMessage());
    }

    @Test
    void requestHistoryCannotBeMutatedByCallers() {
        FakeAiClient client = FakeAiClient.builder()
                .chatResponse("ok")
                .build();

        client.chat(ChatRequest.builder()
                .message(ChatMessage.user("Hello"))
                .build());

        assertThrows(UnsupportedOperationException.class, () -> client.requests().clear());
        assertEquals(1, client.requests().size());
    }

    @Test
    void responseRequestHistoryCannotBeMutatedByCallers() {
        FakeAiClient client = FakeAiClient.builder()
                .responseResult("ok")
                .build();

        client.respond(ResponseRequest.builder()
                .input("Hello")
                .build());

        assertThrows(UnsupportedOperationException.class, () -> client.responseRequests().clear());
        assertEquals(1, client.responseRequests().size());
    }

    private static ChatRequest chatRequest(String content) {
        return ChatRequest.builder()
                .message(ChatMessage.user(content))
                .build();
    }

    private static ResponseRequest responseRequest(String input) {
        return ResponseRequest.builder()
                .input(input)
                .build();
    }

    private static EmbeddingRequest embeddingRequest(String input) {
        return EmbeddingRequest.builder()
                .input(input)
                .build();
    }
}
