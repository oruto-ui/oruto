package org.glavo.oruto.charts.trace;

import org.jetbrains.annotations.NotNullByDefault;

/// Multi-series arrangement policy for {@link BarTrace} collections.
@NotNullByDefault
public enum BarMode {
    /// Places series bars side by side within each category slot.
    GROUP,
    /// Stacks positive bars upward and negative bars downward from zero.
    STACK,
    /// Draws each series centered at full bar width on top of one another.
    OVERLAY
}
