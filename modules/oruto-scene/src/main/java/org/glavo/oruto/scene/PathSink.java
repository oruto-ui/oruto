package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Receives a stream of path operations in contour order.
@SuppressWarnings("exports")
@NotNullByDefault
public interface PathSink {
    /// Begins a new contour.
    void moveTo(float x, float y);

    /// Appends a line.
    void lineTo(float x, float y);

    /// Appends a quadratic Bezier segment.
    void quadTo(float cx, float cy, float x, float y);

    /// Appends a cubic Bezier segment.
    void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y);

    /// Closes the current contour.
    void closePath();
}
