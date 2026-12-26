package org.glavo.oruto.font.tests;

import org.glavo.oruto.font.GlyphOutlineSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Fixed-capacity recorder for small outline tests.
@NotNullByDefault
final class OutlineProbe implements GlyphOutlineSink {
    /// Ordered control points and endpoints.
    final float[] coords = new float[128];
    /// Coordinate cursor and verb counts.
    int used, contours, curves;

    /// Reuses the same storage for successive calls.
    void reset() {
        used = contours = curves = 0;
    }

    /// Records the start point.
    @Override
    public void moveTo(float x, float y) {
        lineTo(x, y);
    }

    /// Records one point.
    @Override
    public void lineTo(float x, float y) {
        coords[used++] = x;
        coords[used++] = y;
    }

    /// Records a quadratic control and endpoint.
    @Override
    public void quadTo(float cx, float cy, float x, float y) {
        curves++;
        lineTo(cx, cy);
        lineTo(x, y);
    }

    /// Records a cubic with both control points.
    @Override
    public void cubicTo(float a, float b, float c, float d, float x, float y) {
        curves++;
        lineTo(a, b);
        lineTo(c, d);
        lineTo(x, y);
    }

    /// Counts completed contours.
    @Override
    public void closePath() {
        contours++;
    }
}
