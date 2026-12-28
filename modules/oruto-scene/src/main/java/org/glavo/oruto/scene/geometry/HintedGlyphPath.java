package org.glavo.oruto.scene.geometry;

import org.glavo.oruto.scene.PathSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Flattens native hinted outlines on a 26.6 point grid with eight fractional bits for coverage.
@NotNullByDefault
public final class HintedGlyphPath implements PathSink {
    /// Maximum subdivision depth, matching the general path segment limit.
    private static final int LIMIT = 16;
    /// Receives a polyline in screen coordinates before the pen translation.
    private final PathSink target;
    /// LCD apertures are sampled independently and do not use overlap supersampling.
    private boolean lcd;
    /// Coverage samples per pixel along each axis.
    private int scale = 1;
    /// Current point in upward-positive 1/256 sample units.
    private double x, y;

    /// Binds the reusable path to its destination.
    HintedGlyphPath(PathSink target) {
        this.target = target;
    }

    /// Clears overlap state for the next glyph.
    void reset(boolean lcd) {
        this.lcd = lcd;
        scale = 1;
    }

    /// Requests finer grayscale coverage before the first contour.
    public void overlappingContours() {
        if (!lcd) scale = 4;
    }

    /// Whether the receiving rasterizer should integrate four samples on each axis.
    public boolean oversampled() {
        return scale == 4;
    }

    /// Converts a fitted coordinate to the outline grid before subdivision.
    private double grid(float value) {
        return Math.floor(value * 64.0 * scale) * 4;
    }

    /// Starts a contour at its quantized origin.
    @Override public void moveTo(float px, float py) {
        x = grid(px);
        y = grid(-py);
        target.moveTo((float) (x / (256 * scale)), (float) (-y / (256 * scale)));
    }

    /// Emits an endpoint on the coverage grid.
    private void point(double u, double v) {
        target.lineTo((float) (u / (256 * scale)), (float) (-v / (256 * scale)));
    }

    /// Ends a straight edge at a fitted outline point.
    @Override public void lineTo(float px, float py) {
        x = grid(px);
        y = grid(-py);
        point(x, y);
    }

    /// Samples at dyadic intervals with at most 1/16 pixel deviation from the chord.
    @Override public void quadTo(float cx, float cy, float px, float py) {
        double u = grid(cx), v = grid(-cy), endX = grid(px), endY = grid(-py);
        double ax = endX - 2 * u + x, ay = endY - 2 * v + y;
        double error = Math.max(Math.abs(ax), Math.abs(ay));
        int count = 1;
        while (Math.floor(error) > 64 && count < (1 << LIMIT)) {
            error *= .25;
            count *= 2;
        }
        for (int i = 1; i < count; i++) {
            double t = (double) i / count;
            point(Math.floor(x + t * (2 * (u - x) + t * ax)), Math.floor(y + t * (2 * (v - y) + t * ay)));
        }
        point(endX, endY);
        x = endX;
        y = endY;
    }

    /// Subdivides cubic outlines before applying the pen origin.
    @Override public void cubicTo(float ax, float ay, float bx, float by, float px, float py) {
        double endX = grid(px), endY = grid(-py);
        cubic(x, y, grid(ax), grid(-ay), grid(bx), grid(-by), endX, endY, 0);
        x = endX;
        y = endY;
    }

    /// Checks both control points against the corresponding chord trisections.
    private static boolean flat(double a, double b, double c, double d) {
        return Math.abs(3 * b - 2 * a - d) <= 128 && Math.abs(3 * c - a - 2 * d) <= 128;
    }

    /// Bisects at the midpoint, rounding each new control only once.
    private void cubic(double x0, double y0, double x1, double y1, double x2, double y2,
                       double x3, double y3, int depth) {
        if (depth == LIMIT || flat(x0, x1, x2, x3) && flat(y0, y1, y2, y3)) {
            point(x3, y3);
            return;
        }
        double ax = x0 + 2 * x1 + x2, ay = y0 + 2 * y1 + y2;
        double bx = x1 + 2 * x2 + x3, by = y1 + 2 * y2 + y3;
        double mx = Math.floor((ax + bx) / 8), my = Math.floor((ay + by) / 8);
        cubic(x0, y0, Math.floor((x0 + x1) / 2), Math.floor((y0 + y1) / 2),
                Math.floor(ax / 4), Math.floor(ay / 4), mx, my, depth + 1);
        cubic(mx, my, Math.floor(bx / 4), Math.floor(by / 4),
                Math.floor((x2 + x3) / 2), Math.floor((y2 + y3) / 2), x3, y3, depth + 1);
    }

    /// Closes the current contour.
    @Override public void closePath() {
        target.closePath();
    }
}
