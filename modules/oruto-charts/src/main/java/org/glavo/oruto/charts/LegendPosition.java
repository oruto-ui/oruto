package org.glavo.oruto.charts;

import org.jetbrains.annotations.NotNullByDefault;

/// Placement of the interactive series legend relative to the plot area.
@NotNullByDefault
public enum LegendPosition {
    /// Horizontal wrapping legend above the plot area.
    TOP,
    /// Horizontal wrapping legend below the X axis.
    BOTTOM,
    /// Vertical stacked legend to the right of the plot area.
    RIGHT,
    /// Hides the legend completely.
    NONE
}
