package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Phase or motion supplied by a pointing device.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PointerAction {
    /// Initial contact or button press.
    DOWN,
    /// Coordinate update.
    MOVE,
    /// Contact or button released.
    UP,
    /// Aborted interaction.
    CANCEL,
    /// Hover entered the surface.
    ENTER,
    /// Hover left the surface.
    LEAVE,
    /// Direct or momentum scroll.
    SCROLL,
    /// Native incremental magnification about the pointer.
    MAGNIFY,
    /// Native clockwise screen-space rotation about the pointer.
    ROTATE
}
