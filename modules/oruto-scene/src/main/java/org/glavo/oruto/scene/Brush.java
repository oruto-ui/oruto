package org.glavo.oruto.scene;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable paint description in local coordinates.
@NotNullByDefault
public sealed interface Brush permits SolidBrush, LinearGradient, RadialGradient {
    /// Wraps a constant color.
    static SolidBrush solid(Color color) {
        return new SolidBrush(color);
    }
}
