package org.glavo.oruto.widgets.docking;

import org.jetbrains.annotations.NotNullByDefault;

/// Directional drop target inside a dock group.
@NotNullByDefault
public enum DockZone {
    /// Merge as an additional tab in the target group.
    CENTER,
    /// Split horizontally, placing the panel on the left.
    LEFT,
    /// Split horizontally, placing the panel on the right.
    RIGHT,
    /// Split vertically, placing the panel on top.
    TOP,
    /// Split vertically, placing the panel on the bottom.
    BOTTOM
}
