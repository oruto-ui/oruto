package org.glavo.oruto.theme.material3.component;

import java.util.EnumMap;
import java.util.Map;
import org.glavo.oruto.scene.Path;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java normalized cubic Bézier polygon library for glitch-free M3 Expressive shape morphing.
/// Every shape uses exactly {@link #SEGMENT_COUNT} closed CCW cubic Bézier segments normalized within unit radius `1.0`.
@NotNullByDefault
final class M3MorphShapes {
    /// Fixed number of cubic Bézier segments per closed shape contour.
    static final int SEGMENT_COUNT = 24;
    /// Packed float count per shape: `[cx1, cy1, cx2, cy2, x, y]` per segment.
    static final int PACKED_LENGTH = SEGMENT_COUNT * 6;
    /// Dense oversampling count used for uniform arc-length resampling.
    private static final int SAMPLE_COUNT = 240;

    /// Cached packed cubic control arrays keyed by preset.
    private static final Map<M3LoadingShape, float[]> PRESETS = buildPresets();

    /// Utility container only.
    private M3MorphShapes() {}

    /// Returns the immutable packed cubic Bézier contour for {@code shape}.
    static float[] of(M3LoadingShape shape) {
        return PRESETS.get(shape);
    }

    /// Interpolates {@code shapeA -> shapeB} at {@code t} (allowing spring overshoot) into {@code scratch}
    /// and constructs a closed {@link Path} scaled by {@code radius} around {@code (cx, cy)}.
    static Path buildMorphedPath(float[] shapeA, float[] shapeB, float t,
                                 float cx, float cy, float radius, float cosR, float sinR,
                                 float[] scratch) {
        for (int i = 0; i < PACKED_LENGTH; i++) {
            scratch[i] = shapeA[i] + (shapeB[i] - shapeA[i]) * t;
        }
        var builder = Path.builder();
        int last = (SEGMENT_COUNT - 1) * 6;
        float sx = scratch[last + 4];
        float sy = scratch[last + 5];
        builder.moveTo(cx + (sx * cosR - sy * sinR) * radius, cy + (sx * sinR + sy * cosR) * radius);
        for (int s = 0; s < SEGMENT_COUNT; s++) {
            int o = s * 6;
            float x1 = scratch[o];
            float y1 = scratch[o + 1];
            float x2 = scratch[o + 2];
            float y2 = scratch[o + 3];
            float x3 = scratch[o + 4];
            float y3 = scratch[o + 5];
            builder.cubicTo(
                    cx + (x1 * cosR - y1 * sinR) * radius, cy + (x1 * sinR + y1 * cosR) * radius,
                    cx + (x2 * cosR - y2 * sinR) * radius, cy + (x2 * sinR + y2 * cosR) * radius,
                    cx + (x3 * cosR - y3 * sinR) * radius, cy + (x3 * sinR + y3 * cosR) * radius);
        }
        builder.closePath();
        return builder.build();
    }

    /// Precomputes all 7 canonical M3 Expressive shapes once.
    private static Map<M3LoadingShape, float[]> buildPresets() {
        var map = new EnumMap<M3LoadingShape, float[]>(M3LoadingShape.class);
        map.put(M3LoadingShape.SOFT_BURST, scallopedPolar(10, 0.72f, 1.0f, 1.8f));
        map.put(M3LoadingShape.COOKIE_9, scallopedPolar(9, 0.80f, 1.0f, 1.2f));
        map.put(M3LoadingShape.PENTAGON, roundedPolygon(5, 0.30f));
        map.put(M3LoadingShape.PILL, rotatedStadium(1.0f, 0.62f, (float) (Math.PI / 4.0)));
        map.put(M3LoadingShape.SUNNY, scallopedPolar(8, 0.76f, 1.0f, 1.5f));
        map.put(M3LoadingShape.COOKIE_4, scallopedPolar(4, 0.70f, 1.0f, 1.1f));
        map.put(M3LoadingShape.OVAL, ellipse(1.0f, 0.72f));
        return map;
    }

    /// Generates a smooth scalloped star/cookie shape via cosine-modulated polar radius.
    private static float[] scallopedPolar(int lobes, float innerR, float outerR, float sharpness) {
        double[] xs = new double[SAMPLE_COUNT];
        double[] ys = new double[SAMPLE_COUNT];
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            double theta = (2.0 * Math.PI * i) / SAMPLE_COUNT;
            double wave = 0.5 + 0.5 * Math.cos(lobes * theta);
            double r = innerR + (outerR - innerR) * Math.pow(wave, sharpness);
            xs[i] = r * Math.cos(theta);
            ys[i] = r * Math.sin(theta);
        }
        return fitClosedCatmullRom(xs, ys);
    }

    /// Generates a regular rounded polygon centered at the origin normalized to max radius `1.0`.
    private static float[] roundedPolygon(int sides, float rounding) {
        double[] vx = new double[sides];
        double[] vy = new double[sides];
        double start = -Math.PI / 2.0;
        for (int i = 0; i < sides; i++) {
            double a = start + (2.0 * Math.PI * i) / sides;
            vx[i] = Math.cos(a);
            vy[i] = Math.sin(a);
        }
        double[] xs = new double[SAMPLE_COUNT];
        double[] ys = new double[SAMPLE_COUNT];
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            double theta = (2.0 * Math.PI * i) / SAMPLE_COUNT;
            // Ray-polygon intersection distance in direction theta.
            double r = polygonRadius(vx, vy, theta);
            // Blend gently toward the inscribed circle for soft MD3 corners.
            double blended = r * (1.0 - rounding) + Math.cos(Math.PI / sides) * rounding;
            xs[i] = blended * Math.cos(theta);
            ys[i] = blended * Math.sin(theta);
        }
        return normalizeAndFit(xs, ys);
    }

    /// Computes ray intersection radius for a convex polygon centered at the origin.
    private static double polygonRadius(double[] vx, double[] vy, double theta) {
        double dx = Math.cos(theta);
        double dy = Math.sin(theta);
        double best = Double.POSITIVE_INFINITY;
        int n = vx.length;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double ex = vx[j] - vx[i];
            double ey = vy[j] - vy[i];
            double denom = dx * ey - dy * ex;
            if (Math.abs(denom) < 1e-9) continue;
            double t = (vx[i] * ey - vy[i] * ex) / denom;
            double u = (vx[i] * dy - vy[i] * dx) / denom;
            if (t > 0.0 && u >= -1e-6 && u <= 1.0 + 1e-6) {
                best = Math.min(best, t);
            }
        }
        return Double.isFinite(best) ? best : 1.0;
    }

    /// Generates an axis-aligned ellipse normalized to unit radius.
    private static float[] ellipse(float rx, float ry) {
        double[] xs = new double[SAMPLE_COUNT];
        double[] ys = new double[SAMPLE_COUNT];
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            double theta = (2.0 * Math.PI * i) / SAMPLE_COUNT;
            xs[i] = rx * Math.cos(theta);
            ys[i] = ry * Math.sin(theta);
        }
        return normalizeAndFit(xs, ys);
    }

    /// Generates a capsule / stadium rotated by {@code angleRad} (default 45° for M3 Expressive Pill).
    private static float[] rotatedStadium(float halfLength, float halfWidth, float angleRad) {
        double[] xs = new double[SAMPLE_COUNT];
        double[] ys = new double[SAMPLE_COUNT];
        double cos = Math.cos(angleRad);
        double sin = Math.sin(angleRad);
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            double theta = (2.0 * Math.PI * i) / SAMPLE_COUNT;
            double ux = Math.cos(theta);
            double uy = Math.sin(theta);
            // Smooth superellipse approximation matching pill silhouette cleanly across polar angles.
            double a = halfLength;
            double b = halfWidth;
            double denom = Math.pow(Math.abs(ux / a), 3.4) + Math.pow(Math.abs(uy / b), 3.4);
            double r = denom <= 1e-12 ? a : Math.pow(denom, -1.0 / 3.4);
            double lx = r * ux;
            double ly = r * uy;
            xs[i] = lx * cos - ly * sin;
            ys[i] = lx * sin + ly * cos;
        }
        return normalizeAndFit(xs, ys);
    }

    /// Scales points so maximum radius from the origin equals `1.0` then fits cubic Bézier segments.
    private static float[] normalizeAndFit(double[] xs, double[] ys) {
        double maxR = 0.0;
        for (int i = 0; i < xs.length; i++) {
            maxR = Math.max(maxR, Math.hypot(xs[i], ys[i]));
        }
        if (maxR > 1e-9) {
            for (int i = 0; i < xs.length; i++) {
                xs[i] /= maxR;
                ys[i] /= maxR;
            }
        }
        return fitClosedCatmullRom(xs, ys);
    }

    /// Arc-length resamples a closed dense polyline into {@link #SEGMENT_COUNT} C1 cubic Bézier segments.
    private static float[] fitClosedCatmullRom(double[] xs, double[] ys) {
        int n = xs.length;
        double[] cum = new double[n + 1];
        for (int i = 0; i < n; i++) {
            int next = (i + 1) % n;
            cum[i + 1] = cum[i] + Math.hypot(xs[next] - xs[i], ys[next] - ys[i]);
        }
        double total = cum[n];
        double[] rx = new double[SEGMENT_COUNT];
        double[] ry = new double[SEGMENT_COUNT];
        int cursor = 0;
        for (int s = 0; s < SEGMENT_COUNT; s++) {
            double target = (total * s) / SEGMENT_COUNT;
            while (cursor < n - 1 && cum[cursor + 1] < target) cursor++;
            int next = (cursor + 1) % n;
            double span = cum[cursor + 1] - cum[cursor];
            double frac = span <= 1e-12 ? 0.0 : (target - cum[cursor]) / span;
            rx[s] = xs[cursor] + (xs[next] - xs[cursor]) * frac;
            ry[s] = ys[cursor] + (ys[next] - ys[cursor]) * frac;
        }
        float[] packed = new float[PACKED_LENGTH];
        for (int s = 0; s < SEGMENT_COUNT; s++) {
            int i0 = Math.floorMod(s - 1, SEGMENT_COUNT);
            int i1 = s;
            int i2 = (s + 1) % SEGMENT_COUNT;
            int i3 = (s + 2) % SEGMENT_COUNT;
            double c1x = rx[i1] + (rx[i2] - rx[i0]) / 6.0;
            double c1y = ry[i1] + (ry[i2] - ry[i0]) / 6.0;
            double c2x = rx[i2] - (rx[i3] - rx[i1]) / 6.0;
            double c2y = ry[i2] - (ry[i3] - ry[i1]) / 6.0;
            int o = s * 6;
            packed[o] = (float) c1x;
            packed[o + 1] = (float) c1y;
            packed[o + 2] = (float) c2x;
            packed[o + 3] = (float) c2y;
            packed[o + 4] = (float) rx[i2];
            packed[o + 5] = (float) ry[i2];
        }
        return packed;
    }
}
