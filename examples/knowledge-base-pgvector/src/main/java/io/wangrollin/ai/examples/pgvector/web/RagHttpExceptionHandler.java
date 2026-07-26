package io.wangrollin.ai.examples.pgvector.web;

import io.wangrollin.ai.error.AiException;
import io.wangrollin.ai.examples.pgvector.workflow.RagWorkflowException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps workflow failures without returning provider bodies, SQL details, or document content. */
@RestControllerAdvice
public class RagHttpExceptionHandler {
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse invalidRequest() {
        return new ErrorResponse("invalid_request");
    }

    @ExceptionHandler(AiException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse aiProviderUnavailable() {
        return new ErrorResponse("ai_provider_unavailable");
    }

    @ExceptionHandler(RagWorkflowException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse retrievalUnavailable() {
        return new ErrorResponse("retrieval_unavailable");
    }

    public record ErrorResponse(String error) {
    }
}
