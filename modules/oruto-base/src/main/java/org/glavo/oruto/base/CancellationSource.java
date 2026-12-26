package org.glavo.oruto.base;

import org.jetbrains.annotations.NotNullByDefault;

/// Publishes a one-way cancellation request across threads.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CancellationSource {
    /// Shared token with no associated source.
    static final CancellationToken NONE = new State();

    /// Read-only token whose flag can only be set by its source.
    @NotNullByDefault
    static final class State implements CancellationToken {
        /// Monotonic cancellation flag.
        private volatile boolean cancelled;

        /// Reports the latest published request.
        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }

    /// Token unique to this source.
    private final State state = new State();

    /// Creates an active source.
    public CancellationSource() {
    }

    /// Returns a stable read-only view.
    public CancellationToken token() {
        return state;
    }

    /// Requests cancellation idempotently.
    public void cancel() {
        state.cancelled = true;
    }

    /// Reports whether cancellation has been requested.
    public boolean isCancelled() {
        return state.cancelled;
    }
}
