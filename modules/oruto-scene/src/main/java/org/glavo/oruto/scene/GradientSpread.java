package org.glavo.oruto.scene;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Color outside the gradient interval.
@NotNullByDefault
public enum GradientSpread {
    /// Extend the endpoint colors.
    CLAMP,
    /// Tile the interval.
    REPEAT,
    /// Reverse every other tile.
    REFLECT
}
