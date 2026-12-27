package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Transition in a platform pointer stream.
@SuppressWarnings("exports")
@NotNullByDefault
public enum HostPointerAction {
    /// Contact or button press.
    DOWN,
    /// Position update.
    MOVE,
    /// Contact end or button release.
    UP,
    /// Interrupted interaction.
    CANCEL,
    /// Entry into the client area.
    ENTER,
    /// Exit from the client area.
    LEAVE,
    /// Wheel or trackpad delta.
    SCROLL,
    /// Native incremental magnification about the pointer.
    MAGNIFY,
    /// Native clockwise screen-space rotation about the pointer.
    ROTATE
}
