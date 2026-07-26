package io.wangrollin.ai.examples.pgvector.workflow;

/** Safe application-level failure for indexing, persistence, or retrieval errors. */
public class RagWorkflowException extends RuntimeException {
    public RagWorkflowException(String message) {
        super(message);
    }

    public RagWorkflowException(String message, Throwable cause) {
        super(message, cause);
    }
}
