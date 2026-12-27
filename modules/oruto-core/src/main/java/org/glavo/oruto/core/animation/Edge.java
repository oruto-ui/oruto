package org.glavo.oruto.core.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical side used as the origin of a slide or reveal.
@SuppressWarnings("exports")
@NotNullByDefault
public enum Edge {
    /// Minimum Y.
    TOP,
    /// Maximum Y.
    BOTTOM,
    /// Minimum X.
    LEFT,
    /// Maximum X.
    RIGHT
}
