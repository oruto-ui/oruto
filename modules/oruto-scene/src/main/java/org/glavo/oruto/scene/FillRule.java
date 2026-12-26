package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Interior classification for filled paths.
@SuppressWarnings("exports")
@NotNullByDefault
public enum FillRule {
    /// Include points with nonzero winding.
    NON_ZERO,
    /// Include points crossed an odd number of times.
    EVEN_ODD
}
