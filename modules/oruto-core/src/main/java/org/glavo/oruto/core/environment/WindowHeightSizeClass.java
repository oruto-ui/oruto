package org.glavo.oruto.core.environment;

import org.jetbrains.annotations.NotNullByDefault;

/// Discrete window height independent of the writing direction.
@NotNullByDefault
public enum WindowHeightSizeClass {
    /// Starts at 0 logical pixels.
    COMPACT,
    /// Starts at 480 logical pixels.
    MEDIUM,
    /// Starts at 900 logical pixels.
    EXPANDED;

    /// Classifies logical pixels. Negative and NaN values use the smallest class.
    public static WindowHeightSizeClass forHeight(float extent) {
        if (extent >= 900) return EXPANDED;
        if (extent >= 480) return MEDIUM;
        return COMPACT;
    }

    /// Whether this class reaches the given threshold.
    public boolean isAtLeast(WindowHeightSizeClass minimum) { return ordinal() >= minimum.ordinal(); }

    /// Whether this class precedes the given threshold.
    public boolean isBelow(WindowHeightSizeClass limit) { return ordinal() < limit.ordinal(); }
}
