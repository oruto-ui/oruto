package org.glavo.oruto.scene.strips;

import org.glavo.oruto.scene.geometry.LineSegmentSink;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Windowed edges retaining winding contributions left of the viewport.
@NotNullByDefault
public final class LineBuffer implements LineSegmentSink, org.glavo.oruto.scene.GlyphBlueZones {
    /// Creates an empty buffer. Call reset before collecting edges.
    public LineBuffer() {}

    /// Directed segment endpoints.
    float[] x0 = new float[64], y0 = new float[64], x1 = new float[64], y1 = new float[64];
    /// Active edges and clip bounds.
    int size, left, top, right, bottom;

    /// Vertical range touched by retained edges.
    int minRow, maxRow;

    /// Starts an empty batch in device coordinates.
    public void reset(int left, int top, int right, int bottom) {
        hint = false;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        minRow = bottom;
        maxRow = top;
        size = 0;
    }

    /// Clips only the vertical extent. Horizontal edges have zero signed area.
    @Override
    public void accept(float ax, float ay, float bx, float by) {
        if (hint) hinter.edge(ax, ay, bx, by);
        if (ay == by || Math.max(ay, by) <= top || Math.min(ay, by) >= bottom || Math.min(ax, bx) >= right) return;
        if (size == x0.length) {
            int n = size * 2;
            x0 = Arrays.copyOf(x0, n);
            y0 = Arrays.copyOf(y0, n);
            x1 = Arrays.copyOf(x1, n);
            y1 = Arrays.copyOf(y1, n);
        }
        float u = Math.clamp(ay, top, bottom), v = Math.clamp(by, top, bottom);
        minRow = Math.min(minRow, (int)Math.min(u, v));
        maxRow = Math.max(maxRow, (int)Math.ceil(Math.max(u, v)));
        // Defer clipping to integration so a smaller work window never rounds a new endpoint.
        if (hint && (u != ay || v != by)) {
            double slope = ((double) bx - ax) / ((double) by - ay);
            ax = (float) (ax + (u - (double) ay) * slope);
            bx = (float) (bx + (v - (double) by) * slope);
            ay = u;
            by = v;
        }
        x0[size] = ax;
        y0[size] = ay;
        x1[size] = bx;
        y1[size++] = by;
    }

    /// Restores device coordinates when an oversized outline extends past the local grid origin.
    void rebaseGlyph() {
        right -= left;
        bottom -= top;
        minRow = bottom;
        maxRow = 0;
        for (int i = 0; i < size; i++) {
            x0[i] -= left;
            x1[i] -= left;
            float a = y0[i] -= top;
            float b = y1[i] -= top;
            minRow = Math.min(minRow, (int) Math.max(0, Math.min(a, b)));
            maxRow = Math.max(maxRow, Math.min(bottom, (int) Math.ceil(Math.max(a, b))));
        }
        left = top = 0;
    }

    /// Pending stem and blue-zone constraints for the current glyph.
    private final VerticalAutoHinter hinter = new VerticalAutoHinter();
    /// Whether vertical grid fitting was requested for this batch.
    private boolean hint;

    /// Captures stem candidates before horizontal edges are culled.
    public void beginHinting(float baseline, float xHeight, float capHeight) {
        hint = true;
        hinter.reset(baseline, xHeight, capHeight);
    }

    /// Applies grid fitting and optional horizontal LCD oversampling before rasterization.
    public void finishGlyph(boolean lcd) {
        if (hint) hinter.apply(this);
        if (lcd) {
            left *= 3;
            right *= 3;
            for (int i = 0; i < size; i++) {
                x0[i] *= 3;
                x1[i] *= 3;
            }
        }
    }
}
