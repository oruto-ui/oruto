package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;

/// Docking edge of a drawer.
@NotNullByDefault
public enum DrawerSide {
    /// Leading horizontal edge.
    START,
    /// Trailing horizontal edge.
    END,
    /// Upper edge.
    TOP,
    /// Lower edge.
    BOTTOM
}
