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

    /// A discarded non-horizontal edge may still close a clipped glyph outside the window.
    boolean clipped;

    /// Vertical range touched by retained edges.
    int minRow, maxRow;

    /// Dense strokes defer clipping until their sweep direction is known.
    private boolean adaptive;
    /// Whether the stored coordinates and clip are transposed.
    boolean transposed;
    /// First device row of the original clip, before microtile alignment.
    int clipTop;

    /// Enables axis selection before the first edge of a complex stroke.
    public void enableAdaptiveSweep(int verbs) {
        adaptive = verbs >= 256;
    }

    /// Starts an empty batch in device coordinates.
    public void reset(int left, int top, int right, int bottom) {
        clipped = hint = adaptive = transposed = false;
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
        if (!adaptive && outside(ax, ay, bx, by)) {
            if (ay != by) clipped = true;
            return;
        }
        if (size == x0.length) {
            int n = size * 2;
            x0 = Arrays.copyOf(x0, n);
            y0 = Arrays.copyOf(y0, n);
            x1 = Arrays.copyOf(x1, n);
            y1 = Arrays.copyOf(y1, n);
        }
        if (adaptive) {
            store(ax, ay, bx, by);
            return;
        }
        collect(ax, ay, bx, by);
    }

    /// Rejects edges without a signed area contribution to the chosen window.
    private boolean outside(float ax, float ay, float bx, float by) {
        return ay == by || Math.max(ay, by) <= top || Math.min(ay, by) >= bottom || Math.min(ax, bx) >= right;
    }

    /// Tracks the active row range of a retained edge.
    private void collect(float ax, float ay, float bx, float by) {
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
        store(ax, ay, bx, by);
    }

    /// Appends to the current endpoint arrays.
    private void store(float ax, float ay, float bx, float by) {
        x0[size] = ax;
        y0[size] = ay;
        x1[size] = bx;
        y1[size++] = by;
    }

    /// Chooses a sweep before discarding horizontal edges or clipping to the work window.
    void prepare() {
        if (!adaptive) return;
        adaptive = false;
        transposed = preferX();
        if (transposed) {
            clipTop = top;
            int l = left, r = right;
            left = top;
            right = bottom;
            top = l & ~3;
            bottom = r;
            minRow = bottom;
            maxRow = top;
            float[] swap = x0;
            x0 = y0;
            y0 = swap;
            swap = x1;
            x1 = y1;
            y1 = swap;
        }
        int n = size;
        size = 0;
        for (int i = 0; i < n; i++) {
            float ax = x0[i], ay = y0[i], bx = x1[i], by = y1[i];
            if (!outside(ax, ay, bx, by)) collect(ax, ay, bx, by);
        }
    }

    /// Total edge travel divided by span estimates mean active chains on each axis.
    private boolean preferX() {
        if (size < 512) return false;
        float l = x0[0], r = l, t = y0[0], b = t;
        double dx = 0, dy = 0;
        for (int i = 0; i < size; i++) {
            l = Math.min(l, Math.min(x0[i], x1[i]));
            r = Math.max(r, Math.max(x0[i], x1[i]));
            t = Math.min(t, Math.min(y0[i], y1[i]));
            b = Math.max(b, Math.max(y0[i], y1[i]));
            dx += Math.abs((double) x0[i] - x1[i]);
            dy += Math.abs((double) y0[i] - y1[i]);
        }
        double activeX = dx / Math.max(1, r - l);
        double activeY = dy / Math.max(1, b - t);
        // Transposition expands repeated vertical interiors into explicit microtiles.
        double pixels = Math.max(0, Math.min(right, r) - Math.max(left, l))
                * (double) Math.max(0, Math.min(bottom, b) - Math.max(top, t));
        return activeY >= 32 && activeY > 3 * activeX && pixels <= 16_777_216;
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
