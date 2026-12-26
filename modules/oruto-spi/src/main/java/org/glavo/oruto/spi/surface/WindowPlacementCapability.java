package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Rect;

/// Logical outer frame. Wayland reports a local extent and ignores global placement.
@NotNullByDefault
@SuppressWarnings("exports")
public interface WindowPlacementCapability {
    /// Current bounds.
    Rect screenBounds();
    /// Requests new placement in virtual desktop coordinates.
    void setScreenBounds(Rect logicalBounds);
}
