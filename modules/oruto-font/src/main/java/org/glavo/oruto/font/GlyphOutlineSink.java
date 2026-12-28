package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Receives closed contours at the requested scale and orientation.
@NotNullByDefault
public interface GlyphOutlineSink {
    /// Signals possible contour overlap before the first move of a fitted TrueType outline.
    default void overlappingContours() {}

    /// Starts a contour.
    void moveTo(float x, float y);

    /// Adds a straight edge.
    void lineTo(float x, float y);

    /// Adds a quadratic edge.
    void quadTo(float cx, float cy, float x, float y);

    /// Adds a cubic edge.
    void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y);

    /// Connects to the start and ends the contour.
    void closePath();
}
