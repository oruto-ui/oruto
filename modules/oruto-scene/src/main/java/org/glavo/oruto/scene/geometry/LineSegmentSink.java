package org.glavo.oruto.scene.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// Receives directed line segments in contour order.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface LineSegmentSink {
    /// Emits one directed segment.
    void accept(float x0, float y0, float x1, float y1);

    /// Starts a contour, including isolated points.
    default void beginContour(float x, float y) {
    }

    /// Distinguishes explicit closure from an open contour.
    default void endContour(boolean closed) {
    }
}
