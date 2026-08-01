package io.wangrollin.ai.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Read-only signal that allows one SDK call to be cancelled cooperatively.
 *
 * <p>Applications obtain tokens from {@link AiCancellationTokenSource} and pass
 * them through {@link AiCallOptions}. A token can be shared by multiple calls
 * when those calls should be cancelled as one unit.
 */
public final class AiCancellationToken {
    private static final Registration NOOP_REGISTRATION = () -> {
    };
    private static final AiCancellationToken NONE = new AiCancellationToken(new State(true));

    private final State state;

    AiCancellationToken(State state) {
        this.state = Objects.requireNonNull(state, "state must not be null");
    }

    /**
     * Returns a token that is never cancelled.
     *
     * @return reusable non-cancelling token
     */
    public static AiCancellationToken none() {
        return NONE;
    }

    /**
     * Returns whether cancellation has been requested.
     *
     * @return {@code true} after the associated source is cancelled
     */
    public boolean isCancellationRequested() {
        return state.isCancelled();
    }

    /**
     * Registers an action to run once when cancellation is requested.
     *
     * <p>The action runs synchronously during cancellation, or immediately on
     * the registering thread when the token was already cancelled. Closing the
     * returned registration prevents future invocation and should be used by
     * long-lived integrations to avoid retaining completed call resources.
     * Runtime failures from one action are isolated so they cannot prevent
     * other cancellation cleanup from running.
     *
     * @param action cancellation action; it should return promptly
     * @return removable registration
     */
    public Registration onCancellation(Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        return state.register(action);
    }

    boolean isNone() {
        return this == NONE;
    }

    /**
     * Handle for removing a cancellation action.
     */
    @FunctionalInterface
    public interface Registration extends AutoCloseable {
        /**
         * Removes the action when it has not run yet.
         */
        @Override
        void close();
    }

    static final class State {
        private final boolean neverCancelled;
        private final Map<Long, Runnable> actions = new LinkedHashMap<>();
        private boolean cancelled;
        private long nextId;

        State(boolean neverCancelled) {
            this.neverCancelled = neverCancelled;
        }

        private synchronized boolean isCancelled() {
            return cancelled;
        }

        private Registration register(Runnable action) {
            if (neverCancelled) {
                return NOOP_REGISTRATION;
            }
            long id;
            synchronized (this) {
                if (cancelled) {
                    id = -1;
                } else {
                    id = nextId++;
                    actions.put(id, action);
                }
            }
            if (id == -1) {
                runSafely(action);
                return NOOP_REGISTRATION;
            }
            long registrationId = id;
            return () -> remove(registrationId);
        }

        boolean cancel() {
            List<Runnable> pending;
            synchronized (this) {
                if (neverCancelled || cancelled) {
                    return false;
                }
                cancelled = true;
                pending = new ArrayList<>(actions.values());
                actions.clear();
            }
            // One faulty observer must not prevent transport and stream cleanup
            // actions registered later in the same token from running.
            pending.forEach(State::runSafely);
            return true;
        }

        private synchronized void remove(long id) {
            actions.remove(id);
        }

        private static void runSafely(Runnable action) {
            try {
                action.run();
            } catch (RuntimeException ignored) {
                // Cancellation is a best-effort fan-out signal. Call resources
                // must still be released when an unrelated observer misbehaves.
            }
        }
    }
}
