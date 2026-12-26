package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Portable pointer feedback.
@NotNullByDefault
public enum CursorShape {
    DEFAULT,
    POINTER,
    TEXT,
    CROSSHAIR,
    MOVE,
    NOT_ALLOWED,
    WAIT,
    PROGRESS,
    GRAB,
    GRABBING,
    RESIZE_EW,
    RESIZE_NS,
    RESIZE_NESW,
    RESIZE_NWSE,
    NONE
}
