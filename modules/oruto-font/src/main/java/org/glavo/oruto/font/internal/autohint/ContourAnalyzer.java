package org.glavo.oruto.font.internal.autohint;

import org.jetbrains.annotations.NotNullByDefault;

/// Bounded edge clusters and a piecewise-linear vertical displacement field.
@NotNullByDefault
final class ContourAnalyzer {
    /// Maximum number of independently fitted rows in one glyph.
    private static final int LIMIT = 192;
    /// Cluster centers, signed horizontal spans and fitted ordinates.
    private final float[] y = new float[LIMIT], span = new float[LIMIT], target = new float[LIMIT];
    /// Edges identified at quadratic or cubic turning points.
    private final boolean[] round = new boolean[LIMIT];
    /// Number of clusters and design space merge distance.
    private int count;
    /// Equivalent of a fraction of a device pixel in design units.
    private float tolerance;
    /// Measured extrema, including curved portions.
    float bottom, top;

    /// Clears all derived metrics.
    void reset(float epsilon) {
        count = 0;
        tolerance = epsilon;
        bottom = Float.POSITIVE_INFINITY;
        top = Float.NEGATIVE_INFINITY;
    }

    /// Adds one path endpoint to the curve bounds.
    void include(float v) {
        bottom = Math.min(bottom, v);
        top = Math.max(top, v);
    }

    /// Combines nearby horizontal tangents, retaining the most extensive sample.
    void edge(float value, float width, boolean curved) {
        include(value);
        if (width == 0 || !Float.isFinite(width) || !Float.isFinite(value)) return;
        int i = 0;
        while (i < count && y[i] < value - tolerance) i++;
        if (i < count && Math.abs(y[i] - value) <= tolerance) {
            if (Math.abs(width) <= Math.abs(span[i])) return;
        } else {
            if (count == LIMIT) return;
            System.arraycopy(y, i, y, i + 1, count - i);
            System.arraycopy(span, i, span, i + 1, count - i);
            System.arraycopy(round, i, round, i + 1, count - i);
            count++;
        }
        y[i] = value;
        span[i] = width;
        round[i] = curved;
    }

    /// Measures a representative thin stroke from consecutive opposite-facing edges.
    float stem(float em) {
        float result = em;
        for (int i = 1; i < count; i++) {
            float distance = y[i] - y[i - 1];
            if (span[i] * span[i - 1] < 0 && distance > em / 32 && distance < result)
                result = distance;
        }
        return result <= em / 4 ? result : 0;
    }

    /// Fits blue anchors first, then links sufficiently strong opposing edges.
    void fit(AutoHintMetrics metrics, float scale) {
        for (int i = 0; i < count; i++) {
            float v = y[i] * scale;
            float anchor = metrics.snap(y[i], round[i], scale);
            if (Float.isFinite(anchor)) target[i] = anchor;
            else {
                float strength = Math.min(1, Math.abs(span[i]) * scale / (round[i] ? 4 : 2));
                target[i] = v + (Math.round(v) - v) * strength * metrics.strength;
            }
            if (i == 0) continue;
            float width = y[i] - y[i - 1], pixels = width * scale;
            if (!Float.isFinite(anchor) && span[i] * span[i - 1] < 0
                    && width >= metrics.stem * .55f && width <= metrics.stem * 1.5f) {
                float standard = Math.max(1, Math.round((width + metrics.stem) * scale / 2));
                float weight = metrics.strength * Math.min(1, pixels);
                target[i] = target[i - 1] + pixels + (standard - pixels) * weight;
            }
            // Preserve a gap even where two edges compete for the same device row.
            target[i] = Math.max(target[i - 1] + pixels * .45f, Math.min(v + .5f, target[i]));
        }
    }

    /// Maps one control point without disturbing horizontal coordinates.
    float map(float v, float scale) {
        if (count == 0) return v * scale;
        int i = 0;
        while (i < count && y[i] < v) i++;
        if (i == 0 || i == count) {
            int a = i == 0 ? 0 : count - 1;
            return target[a] + (v - y[a]) * scale;
        }
        float t = (v - y[i - 1]) / (y[i] - y[i - 1]);
        return target[i - 1] + t * (target[i] - target[i - 1]);
    }
}
