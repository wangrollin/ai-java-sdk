package io.wangrollin.ai.internal.control;

import io.wangrollin.ai.error.AiException;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Response body that closes its delegate when a call is cancelled or times out.
 *
 * <p>The wrapper translates the resulting I/O wake-up back to the stable SDK
 * call-control exception and owns the call control until the stream is closed.
 */
public final class AiControlledInputStream extends FilterInputStream {
    private final AiCallControl control;
    private final String requestDescription;
    private final Runnable closeAction;
    private final Consumer<IOException> completionListener;
    private final AiCallControl.Registration terminationRegistration;
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Wraps a streaming response body and transfers call lifetime ownership to it.
     *
     * @param inputStream provider response body
     * @param control active call control
     * @param requestDescription capitalized operation description
     */
    public AiControlledInputStream(
            InputStream inputStream,
            AiCallControl control,
            String requestDescription) {
        this(inputStream, control, requestDescription, () -> {
        }, failure -> {
        });
    }

    /**
     * Wraps a streaming body and runs an idempotent action whenever its lifetime
     * ends, including cancellation that closes a body before the caller reads it.
     *
     * @param inputStream provider response body
     * @param control active call control
     * @param requestDescription capitalized operation description
     * @param closeAction resource release action, such as returning a concurrency permit
     */
    public AiControlledInputStream(
            InputStream inputStream,
            AiCallControl control,
            String requestDescription,
            Runnable closeAction) {
        this(inputStream, control, requestDescription, closeAction, failure -> {
        });
    }

    /**
     * Wraps a streaming body with separate always-run cleanup and explicit-close
     * completion callbacks. Control-driven cleanup deliberately skips the
     * completion callback because later termination observers own its outcome.
     *
     * @param inputStream provider response body
     * @param control active call control
     * @param requestDescription capitalized operation description
     * @param closeAction resource release action that always runs
     * @param completionListener explicit-close result; {@code null} means success
     */
    public AiControlledInputStream(
            InputStream inputStream,
            AiCallControl control,
            String requestDescription,
            Runnable closeAction,
            Consumer<IOException> completionListener) {
        super(Objects.requireNonNull(inputStream, "inputStream must not be null"));
        this.control = Objects.requireNonNull(control, "control must not be null");
        this.requestDescription = Objects.requireNonNull(
                requestDescription,
                "requestDescription must not be null");
        this.closeAction = Objects.requireNonNull(closeAction, "closeAction must not be null");
        this.completionListener = Objects.requireNonNull(
                completionListener,
                "completionListener must not be null");
        this.terminationRegistration = control.onTermination(this::closeAfterTermination);
    }

    @Override
    public int read() throws IOException {
        control.throwIfStopped(requestDescription);
        try {
            int value;
            try (AiCallControl.Registration ignored = control.startStreamRead()) {
                value = super.read();
            }
            // Some InputStream implementations wake a close-blocked read with
            // EOF instead of IOException. Recheck after every read so that
            // call-control failures remain distinguishable from normal completion.
            control.throwIfStopped(requestDescription);
            return value;
        } catch (IOException failure) {
            throwIfStopped(failure);
            throw failure;
        }
    }

    @Override
    public int read(byte[] bytes, int offset, int length) throws IOException {
        control.throwIfStopped(requestDescription);
        try {
            int count;
            try (AiCallControl.Registration ignored = control.startStreamRead()) {
                count = super.read(bytes, offset, length);
            }
            control.throwIfStopped(requestDescription);
            return count;
        } catch (IOException failure) {
            throwIfStopped(failure);
            throw failure;
        }
    }

    @Override
    public void close() throws IOException {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        // Disarm call controls before closing the body so an explicit caller
        // close remains a normal stream termination even at a timeout race.
        terminationRegistration.close();
        control.close();
        IOException failure = null;
        try {
            super.close();
        } catch (IOException closeFailure) {
            failure = closeFailure;
            throw closeFailure;
        } finally {
            completeClose(failure);
        }
    }

    private void closeAfterTermination() {
        try {
            in.close();
        } catch (IOException ignored) {
            // The next read reports the typed call-control exception. A
            // close failure must not hide the signal that initiated cleanup.
        } finally {
            closeAction.run();
        }
    }

    private void completeClose(IOException failure) {
        try {
            closeAction.run();
        } finally {
            completionListener.accept(failure);
        }
    }

    private void throwIfStopped(IOException cause) {
        AiException failure = control.failure(requestDescription, cause);
        if (failure != null) {
            throw failure;
        }
    }
}
