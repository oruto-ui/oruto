package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// OSC 133 shell boundary in the retained absolute row coordinate system.
@SuppressWarnings("exports")
@NotNullByDefault
public record TerminalCommandMarker(long absoluteRow, State state, @Nullable Integer exitCode) {
    /// Semantic command boundaries.
    @NotNullByDefault
    public enum State {
        /// Prompt begins.
        PROMPT,
        /// Editable command begins.
        COMMAND,
        /// Program output begins.
        OUTPUT,
        /// Command completed, optionally with an exit status.
        FINISHED
    }
}
