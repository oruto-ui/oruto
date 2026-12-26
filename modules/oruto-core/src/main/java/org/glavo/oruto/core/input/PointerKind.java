package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical class of a pointing device.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PointerKind {
    /// Precise hovering cursor.
    MOUSE,
    /// Direct contact with optional hit slop.
    TOUCH,
    /// Stylus or eraser.
    PEN
}
