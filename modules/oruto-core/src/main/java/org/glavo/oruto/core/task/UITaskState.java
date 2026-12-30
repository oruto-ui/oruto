package org.glavo.oruto.core.task;

import org.jetbrains.annotations.NotNullByDefault;

/// Lifecycle state of a {@link UITask} or {@link RestartableTask}.
@NotNullByDefault
public enum UITaskState {
    /// Created and not yet started.
    READY,
    /// Executing on a background dispatcher.
    RUNNING,
    /// Completed normally with a result.
    SUCCEEDED,
    /// Cancelled before completion.
    CANCELLED,
    /// Terminated with an uncaught exception.
    FAILED;

    /// Returns whether this state is final ({@link #SUCCEEDED}, {@link #CANCELLED}, or {@link #FAILED}).
    public boolean isTerminal() {
        return this == SUCCEEDED || this == CANCELLED || this == FAILED;
    }
}
