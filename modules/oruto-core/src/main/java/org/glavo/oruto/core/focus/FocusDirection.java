package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical navigation in projected viewport coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
public enum FocusDirection {
    /// Decreasing Y.
    UP,
    /// Increasing Y.
    DOWN,
    /// Decreasing X.
    LEFT,
    /// Increasing X.
    RIGHT
}
