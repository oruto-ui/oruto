package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;

/// OSC 9 progress with a percentage in the range 0 to 100.
@SuppressWarnings("exports")
@NotNullByDefault
public record TerminalProgress(State state, int percent) {
    /// Progress states in wire order.
    @NotNullByDefault
    public enum State {
        /// No active task.
        HIDDEN,
        /// Determinate progress.
        NORMAL,
        /// Failed task.
        ERROR,
        /// Task with unknown completion time.
        INDETERMINATE,
        /// Suspended task.
        PAUSED
    }

    /// Limits external percentages to the display range.
    public TerminalProgress { percent = Math.clamp(percent, 0, 100); }
}
