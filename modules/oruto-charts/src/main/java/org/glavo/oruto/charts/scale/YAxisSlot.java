package org.glavo.oruto.charts.scale;

import org.jetbrains.annotations.NotNullByDefault;

/// Identifies which vertical axis scale a Cartesian trace or annotation binds to.
@NotNullByDefault
public enum YAxisSlot {
    /// Primary left-hand vertical axis.
    PRIMARY,
    /// Optional secondary right-hand vertical axis.
    SECONDARY
}
