package org.glavo.oruto.core.environment;

import org.jetbrains.annotations.NotNullByDefault;

/// Discrete window width independent of the writing direction.
@NotNullByDefault
public enum WindowSizeClass {
    /// Starts at 0 logical pixels.
    COMPACT,
    /// Starts at 600 logical pixels.
    MEDIUM,
    /// Starts at 840 logical pixels.
    EXPANDED,
    /// Starts at 1200 logical pixels.
    LARGE,
    /// Starts at 1600 logical pixels.
    EXTRA_LARGE;

    /// Classifies logical pixels. Negative and NaN values use the smallest class.
    public static WindowSizeClass forWidth(float extent) {
        if (extent >= 1600) return EXTRA_LARGE;
        if (extent >= 1200) return LARGE;
        if (extent >= 840) return EXPANDED;
        if (extent >= 600) return MEDIUM;
        return COMPACT;
    }

    /// Whether this class reaches the given threshold.
    public boolean isAtLeast(WindowSizeClass minimum) { return ordinal() >= minimum.ordinal(); }

    /// Whether this class precedes the given threshold.
    public boolean isBelow(WindowSizeClass limit) { return ordinal() < limit.ordinal(); }
}
