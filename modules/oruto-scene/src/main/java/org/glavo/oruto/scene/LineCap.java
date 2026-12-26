package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Treatment of open stroke ends.
@SuppressWarnings("exports")
@NotNullByDefault
public enum LineCap {
    /// Stop at the endpoint.
    BUTT,
    /// Add a semicircle.
    ROUND,
    /// Extend by half the width.
    SQUARE
}
