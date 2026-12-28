package org.glavo.oruto.font.internal.autohint;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Arrays;
import org.glavo.oruto.font.*;

/// Captures Bézier commands and computes their exact vertical extrema before flattening.
@NotNullByDefault
public final class AutoHinter implements GlyphOutlineSink {
    /// Contour statistics for calibration or replay.
    final ContourAnalyzer edges = new ContourAnalyzer();
    /// Command arities and control points in design coordinates.
    private byte[] ops = new byte[64];
    /// Interleaved horizontal and vertical coordinates.
    private float[] points = new float[256];
    /// Active command and coordinate counts.
    private int commands, used;
    /// Previous point and start of the current contour.
    private float x, y, firstX, firstY;

    /// Emits a light-fitted outline without altering curve types or text advances.
    public boolean emit(FontFace face, int glyph, float size, boolean flip, GlyphOutlineSink sink,
                        GlyphOutlineScratch scratch, AutoHintMetrics metrics) {
        float horizontal = size / face.unitsPerEm();
        reset(Math.min(face.unitsPerEm() / 100f, .12f / horizontal));
        if (!face.emitOutline(glyph, face.unitsPerEm(), false, this, scratch)) return false;
        float scale = metrics.verticalScale(horizontal, face.unitsPerEm());
        float shift = metrics.joiningShift(this, scale);
        if (Float.isNaN(shift)) edges.fit(metrics, scale);
        int p = 0;
        float sign = flip ? -1 : 1;
        for (int i = 0; i < commands; i++) {
            int op = ops[i];
            if (op == 0) {
                sink.closePath();
                continue;
            }
            float a = points[p++] * horizontal, b = map(points[p++], scale, shift) * sign;
            if (op == -1) sink.moveTo(a, b);
            else if (op == 1) sink.lineTo(a, b);
            else {
                float c = points[p++] * horizontal, d = map(points[p++], scale, shift) * sign;
                if (op == 2) sink.quadTo(a, b, c, d);
                else sink.cubicTo(a, b, c, d, points[p++] * horizontal, map(points[p++], scale, shift) * sign);
            }
        }
        return true;
    }

    /// Applies either a common join translation or the local edge map.
    private float map(float y, float scale, float shift) {
        return Float.isNaN(shift) ? edges.map(y, scale) : y * scale + shift;
    }

    /// Marks the endpoint heights present in this reference letter.
    void vote(int[] votes, int bit) {
        int p = 0;
        for (int i = 0; i < commands; i++) {
            if (ops[i] == 0) continue;
            p += 2 * Math.abs(ops[i]);
            int row = Math.round(points[p - 1]);
            if (row >= 0 && row < votes.length) votes[row] |= bit;
        }
    }

    /// Recognizes both joining edges on a contextual form.
    boolean contains(int bottom, int top) {
        boolean lower = false, upper = false;
        for (int i = 1; i < used; i += 2) {
            int row = Math.round(points[i]);
            lower |= row == bottom;
            upper |= row == top;
            if (lower && upper) return true;
        }
        return false;
    }

    /// Starts a new reference or target outline.
    void reset(float tolerance) {
        commands = used = 0;
        edges.reset(tolerance);
    }

    /// Records a path operation.
    private void op(int value) {
        if (commands == ops.length) ops = Arrays.copyOf(ops, commands * 2);
        ops[commands++] = (byte) value;
    }

    /// Appends an endpoint or control point.
    private void add(float a, float b) {
        if (used == points.length) points = Arrays.copyOf(points, used * 2);
        points[used++] = a;
        points[used++] = b;
    }

    /// Opens a contour.
    @Override public void moveTo(float a, float b) {
        op(-1);
        add(a, b);
        firstX = x = a;
        firstY = y = b;
        edges.include(b);
    }

    /// Measures near-horizontal line segments.
    private void segment(float a, float b) {
        if (Math.abs(b - y) * 8 <= Math.abs(a - x)) edges.edge((b + y) / 2, a - x, false);
        edges.include(b);
        x = a;
        y = b;
    }

    /// Records a straight edge.
    @Override public void lineTo(float a, float b) {
        op(1);
        add(a, b);
        segment(a, b);
    }

    /// Evaluates the vertical derivative root of a quadratic segment.
    @Override public void quadTo(float a, float b, float u, float v) {
        op(2);
        add(a, b);
        add(u, v);
        float denominator = y - 2 * b + v;
        if (denominator != 0) {
            float t = (y - b) / denominator;
            if (t >= 0 && t <= 1) edges.edge(y + t * (b - y), u - x, true);
        } else if (y == b) edges.edge(y, u - x, false);
        edges.include(v);
        x = u;
        y = v;
    }

    /// Evaluates a cubic at a derivative root in the unit interval.
    private void root(double t, float b, float d, float u, float v) {
        if (!(t >= 0 && t <= 1)) return;
        double r = 1 - t;
        edges.edge((float) (r*r*r*y + 3*r*r*t*b + 3*r*t*t*d + t*t*t*v), u - x, true);
    }

    /// Locates both possible horizontal tangents of a cubic.
    @Override public void cubicTo(float a, float b, float c, float d, float u, float v) {
        op(3);
        add(a, b);
        add(c, d);
        add(u, v);
        double m = -y + 3.0 * b - 3.0 * d + v, n = y - 2.0 * b + d, k = b - y;
        if (m == 0) {
            if (n != 0) root(-k / (2 * n), b, d, u, v);
            else if (k == 0) edges.edge(y, u - x, false);
        } else if (n * n >= m * k) {
            double h = Math.sqrt(n * n - m * k);
            root((-n - h) / m, b, d, u, v);
            root((-n + h) / m, b, d, u, v);
        }
        edges.include(v);
        x = u;
        y = v;
    }

    /// Includes the implicit closing edge.
    @Override public void closePath() {
        op(0);
        segment(firstX, firstY);
    }
}
