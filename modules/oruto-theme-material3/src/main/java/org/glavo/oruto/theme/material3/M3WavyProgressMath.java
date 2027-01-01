package org.glavo.oruto.theme.material3;

import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared sinusoidal geometry, smoothstep damping, and cached buffer helpers for MD3 Expressive wavy progress indicators.
@NotNullByDefault
final class M3WavyProgressMath {
    /// Default linear wavy wavelength in logical dp.
    static final float LINEAR_WAVELENGTH = 40f;
    /// Default linear wavy peak amplitude in logical dp.
    static final float LINEAR_AMPLITUDE = 3f;
    /// Default linear wavy stroke width in logical dp.
    static final float LINEAR_STROKE = 4f;
    /// Default linear wave phase scroll speed in logical dp per second.
    static final float LINEAR_PHASE_SPEED = 40f;

    /// Default circular wavy wavelength in logical dp (yields ~6-8 lobes around a 40dp ring).
    static final float CIRCULAR_WAVELENGTH = 20f;
    /// Default circular wavy radial amplitude in logical dp.
    static final float CIRCULAR_AMPLITUDE = 1.6f;
    /// Default circular wavy stroke width in logical dp.
    static final float CIRCULAR_STROKE = 4f;
    /// Shared default round-capped, round-joined `4dp` stroke.
    static final Stroke DEFAULT_STROKE = Stroke.width(4f).capRound().joinRound();

    /// Maximum sample spacing along a linear wave in logical dp.
    private static final float LINEAR_SAMPLE_STEP = 2f;
    /// Maximum arc length spacing along a circular wave in logical dp.
    private static final float CIRCULAR_SAMPLE_STEP = 1.5f;

    /// Utility helpers only.
    private M3WavyProgressMath() {}

    /// Evaluates the Hermite smoothstep interpolation between {@code edge0} and {@code edge1}.
    static float smoothstep(float edge0, float edge1, float x) {
        if (edge0 == edge1) return x < edge0 ? 0f : 1f;
        float t = Math.clamp((x - edge0) / (edge1 - edge0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /// Computes MD3 Expressive amplitude damping tapering smoothly to `0` near progress `0` and `1`.
    static float amplitudeScale(float progress) {
        float v = Math.clamp(progress, 0f, 1f);
        return smoothstep(0f, 0.08f, v) * smoothstep(1f, 0.92f, v);
    }

    /// Computes preferred linear wavy indicator block extent ensuring peaks never clip.
    static float linearBlockExtent(float stroke, float amplitude) {
        return Math.max(4f, stroke + 2f * Math.max(0f, amplitude) + 2f);
    }

    /// Ensures {@code buffer} can hold at least {@code required} floats, growing only when needed.
    static float[] ensureCapacity(float[] buffer, int required) {
        return buffer.length >= required ? buffer : new float[Math.max(required, buffer.length * 2)];
    }

    /// Returns a round-capped, round-joined stroke matching {@code width}, reusing the default `4dp` instance.
    static Stroke roundStroke(float width) {
        return width == 4f ? DEFAULT_STROKE : Stroke.width(width).capRound().joinRound();
    }

    /// Samples a horizontal or vertical sinusoidal polyline into {@code coords} and returns the vertex count.
    static int sampleLinearWave(float start, float end, float centerCross, boolean vertical,
                                float wavelength, float amplitude, float phaseRad, float[] coords) {
        float span = end - start;
        if (!(span > 0f)) return 0;
        int segments = Math.max(2, (int) Math.ceil(span / LINEAR_SAMPLE_STEP));
        int count = segments + 1;
        double omega = Math.TAU / Math.max(1f, wavelength);
        for (int i = 0; i < count; i++) {
            float d = span * i / segments;
            float along = start + d;
            float cross = centerCross + amplitude * (float) Math.sin(omega * d + phaseRad);
            int idx = i * 2;
            if (vertical) {
                coords[idx] = cross;
                coords[idx + 1] = along;
            } else {
                coords[idx] = along;
                coords[idx + 1] = cross;
            }
        }
        return count;
    }

    /// Samples a circular modulated arc into {@code coords} and returns the vertex count.
    static int sampleCircularWave(float cx, float cy, float baseRadius, double startAngle, double sweepAngle,
                                  int lobes, float amplitude, float phaseRad, float[] coords) {
        if (!(sweepAngle > 0.0) || !(baseRadius > 0f)) return 0;
        double arcLength = baseRadius * sweepAngle;
        int segments = Math.max(8, (int) Math.ceil(arcLength / CIRCULAR_SAMPLE_STEP));
        int count = segments + 1;
        for (int i = 0; i < count; i++) {
            double theta = startAngle + sweepAngle * i / segments;
            float r = baseRadius + amplitude * (float) Math.sin(lobes * theta + phaseRad);
            int idx = i * 2;
            coords[idx] = cx + r * (float) Math.cos(theta);
            coords[idx + 1] = cy + r * (float) Math.sin(theta);
        }
        return count;
    }

    /// Computes the integer lobe count around a circle for the requested wavelength in logical dp.
    static int circularLobes(float radius, float wavelength) {
        if (!(radius > 0f)) return 6;
        return Math.max(6, Math.round((float) (Math.TAU * radius) / Math.max(1f, wavelength)));
    }

    /// Builds a polyline {@link Path} from the first {@code vertexCount} `(x, y)` pairs in {@code coords}.
    static Path buildPolyline(float[] coords, int vertexCount) {
        var builder = Path.builder();
        if (vertexCount <= 0) return builder.build();
        builder.moveTo(coords[0], coords[1]);
        for (int i = 1; i < vertexCount; i++) {
            int idx = i * 2;
            builder.lineTo(coords[idx], coords[idx + 1]);
        }
        return builder.build();
    }
}
