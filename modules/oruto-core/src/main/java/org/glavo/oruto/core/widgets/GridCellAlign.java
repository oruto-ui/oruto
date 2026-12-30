package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Per-axis alignment of a child inside its assigned {@link GridWidget} cell area.
@NotNullByDefault
public enum GridCellAlign {
    /// Aligns the child to the logical start edge of the cell.
    START,
    /// Centers the child within the cell.
    CENTER,
    /// Aligns the child to the logical end edge of the cell.
    END,
    /// Stretches the child to fill the cell along this axis.
    STRETCH,
    /// Aligns children in the same row (or column in vertical writing modes) by their baseline.
    BASELINE
}
