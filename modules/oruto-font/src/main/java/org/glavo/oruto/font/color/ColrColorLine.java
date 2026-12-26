package org.glavo.oruto.font.color;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Indexed gradient stops with foreground and opacity resolved.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ColrColorLine {
    /// Number of stops.
    int stopCount();
    /// Position along the gradient.
    float stopOffset(int index);
    /// Straight color including stop opacity.
    Color stopColor(int index);
}
