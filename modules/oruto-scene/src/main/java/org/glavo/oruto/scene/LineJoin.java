package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Treatment of stroke corners.
@SuppressWarnings("exports")
@NotNullByDefault
public enum LineJoin {
    /// Intersect outer edges up to the miter limit.
    MITER,
    /// Use a circular arc.
    ROUND,
    /// Connect outer corners directly.
    BEVEL
}
