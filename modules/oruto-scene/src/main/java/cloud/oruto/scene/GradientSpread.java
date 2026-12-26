package cloud.oruto.scene;

import cloud.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Color outside the gradient interval.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GradientSpread {
    /// Extend the endpoint colors.
    CLAMP,
    /// Tile the interval.
    REPEAT,
    /// Reverse every other tile.
    REFLECT
}
