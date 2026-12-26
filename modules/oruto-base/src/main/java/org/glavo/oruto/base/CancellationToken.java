package org.glavo.oruto.base;

import org.jetbrains.annotations.NotNullByDefault;

/// Read-only view of a cancellation request.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface CancellationToken permits CancellationSource.State {
    /// Returns the shared token that never cancels.
    static CancellationToken none() {
        return CancellationSource.NONE;
    }

    /// Returns whether cancellation has been requested on any thread.
    boolean isCancelled();

    /// Throws OperationCancelledException if cancellation was requested.
    default void throwIfCancelled() {
        if (isCancelled()) {
            throw new OperationCancelledException();
        }
    }
}
