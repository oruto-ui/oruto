package org.glavo.oruto.font.color;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Receives balanced paint commands in design units with Y pointing up.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ColrPainter {
    /// Concatenates a local transform.
    void pushTransform(Affine transform);
    /// Restores the previous transform.
    void popTransform();
    /// Intersects with a glyph outline.
    void pushClipGlyph(int glyphId);
    /// Intersects with a design box.
    void pushClipRect(Rect bounds);
    /// Restores the previous clip.
    void popClip();
    /// Isolates the next paints for compositing.
    void pushLayer(ColrCompositeMode mode);
    /// Composites the isolated paints.
    void popLayer();
    /// Fills the current clip.
    void fillSolid(Color color);
    /// Fills with a three-point linear gradient.
    void fillLinearGradient(Point p0, Point p1, Point p2, ColrExtend extend, ColrColorLine colorLine);
    /// Fills between two circles.
    void fillRadialGradient(Point c0, float r0, Point c1, float r1, ColrExtend extend, ColrColorLine colorLine);
    /// Fills an angular sweep in degrees.
    void fillSweepGradient(Point center, float startAngleDegrees, float endAngleDegrees,
                           ColrExtend extend, ColrColorLine colorLine);
}
