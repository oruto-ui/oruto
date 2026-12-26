package org.glavo.oruto.tui.spi;

import org.jetbrains.annotations.NotNullByDefault;

/// Character-grid dimensions of a terminal viewport.
@SuppressWarnings("exports")
@NotNullByDefault
public record TerminalSize(int columns, int rows) {
    /// Rejects zero or negative cell dimensions.
    public TerminalSize {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("Terminal dimensions must be >= 1: " + columns + "x" + rows);
        }
    }

    /// Total number of cells in the grid.
    public int cellCount() {
        return Math.multiplyExact(columns, rows);
    }
}
