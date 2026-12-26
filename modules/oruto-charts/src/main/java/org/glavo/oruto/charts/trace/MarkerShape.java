package org.glavo.oruto.charts.trace;

import org.jetbrains.annotations.NotNullByDefault;

/// Vector glyph shape rendered at data vertices in scatter, bubble, or marked line traces.
@NotNullByDefault
public enum MarkerShape {
    /// No marker glyph.
    NONE,
    /// Filled circle.
    CIRCLE,
    /// Filled axis-aligned square.
    SQUARE,
    /// Filled 45-degree rotated diamond.
    DIAMOND,
    /// Filled upward-pointing triangle.
    TRIANGLE_UP,
    /// Stroked plus/crosshair symbol.
    CROSS,
    /// Hollow stroked ring.
    RING
}
