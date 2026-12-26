package org.glavo.oruto.scene.strips;

import org.jetbrains.annotations.*;

/// Reusable piecewise-linear vertical stem map. Close stems never collapse to one row.
@NotNullByDefault
public final class VerticalAutoHinter {
    private final float[] anchors = new float[64];
    private int count;
    private float min, max;

    public VerticalAutoHinter() {}

    void reset(float baseline, float xHeight, float capHeight) {
        count = 0;
        min = Float.POSITIVE_INFINITY;
        max = Float.NEGATIVE_INFINITY;
        add(baseline);
        if (capHeight > 0) add(baseline - capHeight);
        if (xHeight > 0) add(baseline - xHeight);
    }

    void edge(float x, float y, float u, float v) {
        min = Math.min(min, Math.min(y, v));
        max = Math.max(max, Math.max(y, v));
        if (y == v && Math.abs(x - u) >= .65f) add(y);
    }

    private void add(float value) {
        if (count == anchors.length || !Float.isFinite(value)) return;
        int i = 0;
        while (i < count && anchors[i] < value) i++;
        if (i > 0 && Math.round(anchors[i-1]) == Math.round(value)
                || i < count && Math.round(anchors[i]) == Math.round(value)) return;
        System.arraycopy(anchors, i, anchors, i + 1, count++ - i);
        anchors[i] = value;
    }

    /// Maps a physical Y coordinate without modifying horizontal spacing.
    public float map(float y) {
        if (count == 0) return y;
        int i = 0;
        while (i < count && anchors[i] < y) i++;
        if (i == 0 || i == count) {
            float a = anchors[i == 0 ? 0 : i-1];
            return y + (Math.round(a) - a);
        }
        float a = anchors[i-1], b = anchors[i];
        return Math.round(a) + (y-a) / (b-a) * (Math.round(b) - Math.round(a));
    }

    void apply(LineBuffer lines) {
        add(min);
        add(max);
        lines.minRow = lines.bottom;
        lines.maxRow = lines.top;
        for (int i = 0; i < lines.size; i++) {
            float a = lines.y0[i] = Math.clamp(map(lines.y0[i]), lines.top, lines.bottom);
            float b = lines.y1[i] = Math.clamp(map(lines.y1[i]), lines.top, lines.bottom);
            lines.minRow = Math.min(lines.minRow, (int) Math.floor(Math.min(a,b)));
            lines.maxRow = Math.max(lines.maxRow, (int) Math.ceil(Math.max(a,b)));
        }
    }
}
