package org.glavo.oruto.core.task;

import org.glavo.oruto.base.CancellationToken;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Thread-safe worker-facing handle passed into a {@link UITaskBody}.
@NotNullByDefault
public interface UITaskContext {
    /// Cooperative cancellation token observed from the worker thread.
    CancellationToken cancellation();

    /// Reports determinate progress when {@code totalWork > 0} (clamped to {@code [0, 1]})
    /// or indeterminate progress ({@code -1}) otherwise.
    void updateProgress(double workDone, double totalWork);

    /// Convenience overload for integer work counts.
    default void updateProgress(long workDone, long totalWork) {
        updateProgress((double) workDone, (double) totalWork);
    }

    /// Switches progress reporting to indeterminate ({@code -1.0}).
    void updateIndeterminate();

    /// Reports a coalesced human-readable status message.
    void updateMessage(String message);

    /// Immutable coalesced update merging independent progress and message fields.
    @NotNullByDefault
    record ProgressSnapshot(
            double workDone,
            double totalWork,
            double progress,
            @Nullable String message,
            boolean hasProgress,
            boolean hasMessage
    ) {
        /// Atomically merges {@code incoming} on top of {@code previous} without losing either field.
        static ProgressSnapshot merge(@Nullable ProgressSnapshot previous, ProgressSnapshot incoming) {
            if (previous == null) return incoming;
            return new ProgressSnapshot(
                    incoming.hasProgress ? incoming.workDone : previous.workDone,
                    incoming.hasProgress ? incoming.totalWork : previous.totalWork,
                    incoming.hasProgress ? incoming.progress : previous.progress,
                    incoming.hasMessage ? incoming.message : previous.message,
                    previous.hasProgress || incoming.hasProgress,
                    previous.hasMessage || incoming.hasMessage
            );
        }
    }
}
