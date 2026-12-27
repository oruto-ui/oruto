package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// Writer-thread handle for a single monotonic deadline.
@SuppressWarnings("exports")
@NotNullByDefault
public interface DeadlineHandle {
    /// Cancels a pending action. Repeated calls have no effect.
    void cancel();

    /// Whether the action was cancelled before firing.
    boolean isCancelled();

    /// Whether the action has fired or been cancelled.
    boolean isDone();
}
