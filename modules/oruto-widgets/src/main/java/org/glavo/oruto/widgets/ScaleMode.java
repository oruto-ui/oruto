package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Orientation and tick placement mode for {@link ScaleWidget}.
@NotNullByDefault
public enum ScaleMode {
    /// Horizontal track along the bottom edge with ticks and labels extending upward.
    HORIZONTAL_TOP,
    /// Horizontal track along the top edge with ticks and labels extending downward.
    HORIZONTAL_BOTTOM,
    /// Vertical track along the end edge with ticks and labels extending toward start.
    VERTICAL_START,
    /// Vertical track along the start edge with ticks and labels extending toward end.
    VERTICAL_END,
    /// Circular arc scale with ticks and labels oriented inward toward the center.
    ROUND_INNER,
    /// Circular arc scale with ticks and labels oriented outward away from the center.
    ROUND_OUTER
}
