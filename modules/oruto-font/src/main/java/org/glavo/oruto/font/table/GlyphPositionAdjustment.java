package org.glavo.oruto.font.table;

import org.jetbrains.annotations.NotNullByDefault;

/// Caller-owned accumulator of design-unit positioning adjustments.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GlyphPositionAdjustment {
    /// Horizontal and vertical placement deltas.
    private int xPlacement, yPlacement;
    /// Horizontal and vertical advance deltas.
    private int xAdvance, yAdvance;

    /// Starts with no adjustment.
    public GlyphPositionAdjustment() {
    }

    /// Resets all four deltas.
    public void clear() {
        xPlacement = yPlacement = xAdvance = yAdvance = 0;
    }

    /// Accumulates one ValueRecord.
    void add(int x, int y, int dx, int dy) {
        xPlacement += x;
        yPlacement += y;
        xAdvance += dx;
        yAdvance += dy;
    }

    /// Horizontal placement delta.
    public int xPlacement() {
        return xPlacement;
    }

    /// Vertical placement delta.
    public int yPlacement() {
        return yPlacement;
    }

    /// Horizontal advance delta.
    public int xAdvance() {
        return xAdvance;
    }

    /// Vertical advance delta.
    public int yAdvance() {
        return yAdvance;
    }
}
