package org.glavo.oruto.scene.geometry;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.PathSink;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Iterative Wang subdivision in transformed coordinates.
@NotNullByDefault
public final class PathFlattener implements PathSink {
    /// Convenience workspace per recording thread.
    private static final ThreadLocal<PathFlattener> LOCAL = ThreadLocal.withInitial(PathFlattener::new);
    /// Reusable input adapter for native glyphs in device pixels.
    private final HintedGlyphPath hinted = new HintedGlyphPath(this);
    /// Device mapping.
    private double a, b, c, d, e, f;
    /// Current point and contour start.
    private double x, y, sx, sy;
    /// Maximum deviation in destination units.
    private double tolerance;
    /// Closure policy and contour state.
    private boolean close, open, drawn;
    /// Borrowed destination during traversal.
    private @Nullable LineSegmentSink sink;

    /// Creates a reusable streaming flattener.
    public PathFlattener() {
    }

    /// Returns the input for a native hinted glyph after begin. Glyph coordinates use screen Y
    /// and physical pixels. Subdivision precedes the fractional pen translation.
    public HintedGlyphPath hintedGlyph(boolean lcd) {
        hinted.reset(lcd);
        return hinted;
    }

    /// Whether the last native input requested grayscale supersampling.
    public boolean oversampledGlyph() {
        return hinted.oversampled();
    }

    /// Emits transformed segments with a positive finite error tolerance.
    public static void flatten(Path path, Affine transform, float tolerance, boolean closeSubpaths,
                               LineSegmentSink sink) {
        var worker = LOCAL.get();
        if (worker.sink != null) {
            worker = new PathFlattener();
        }
        worker.begin(transform.m00(), transform.m01(), transform.m02(), transform.m10(), transform.m11(),
                transform.m12(), tolerance, closeSubpaths, sink);
        try {
            path.forEach(worker);
            worker.finish();
        } finally {
            worker.sink = null;
        }
    }

    /// Starts a new path with a row-major double-precision mapping.
    public void begin(double a, double b, double c, double d, double e, double f, float tolerance,
                      boolean closeSubpaths, LineSegmentSink sink) {
        if (!(tolerance > 0) || !Float.isFinite(tolerance)) {
            throw new IllegalArgumentException("Invalid tolerance");
        }
        this.a = a;
        this.b = b;
        this.c = c;
        this.d = d;
        this.e = e;
        this.f = f;
        this.tolerance = tolerance;
        this.sink = Objects.requireNonNull(sink);
        close = closeSubpaths;
        open = drawn = false;
        sx = sy = 0;
    }

    /// Flushes the final contour.
    public void finish() {
        end(close);
        sink = null;
    }

    /// Completes a nonempty contour, adding at most one closing edge.
    private void end(boolean closed) {
        if (open) {
            if (closed && drawn && (x != sx || y != sy)) {
                emit(sx, sy);
            }
            sink.endContour(closed);
            open = false;
        }
    }

    /// Begins a transformed contour.
    @Override
    public void moveTo(float px, float py) {
        end(close);
        sx = a * px + b * py + c;
        sy = d * px + e * py + f;
        start();
    }

    /// Establishes the current point.
    private void start() {
        open = true;
        drawn = false;
        x = sx;
        y = sy;
        sink.beginContour((float) x, (float) y);
    }

    /// Advances to a transformed endpoint.
    private void emit(double u, double v) {
        sink.accept((float) x, (float) y, (float) u, (float) v);
        x = u;
        y = v;
        drawn = true;
    }

    /// Emits a straight edge.
    @Override
    public void lineTo(float px, float py) {
        if (!open) start();
        emit(a * px + b * py + c, d * px + e * py + f);
    }

    /// Upper bound on segments emitted per curve to prevent stalls under extreme scales.
    private static final int MAX_SEGMENTS = 1 << 16;

    /// Wang's bound is degree * (degree - 1) * max second difference / (8 * n^2).
    private int count(double bound) {
        double n = Math.ceil(Math.sqrt(bound / tolerance));
        if (!(n >= 1)) {
            return 1;
        }
        return (int) Math.min(n, MAX_SEGMENTS);
    }

    /// Samples a quadratic and forwards the exact endpoint.
    @Override
    public void quadTo(float cx, float cy, float px, float py) {
        if (!open) start();
        double x0 = x, y0 = y, x1 = a * cx + b * cy + c, y1 = d * cx + e * cy + f;
        double x2 = a * px + b * py + c, y2 = d * px + e * py + f;
        double qx = x0 - 2 * x1 + x2, qy = y0 - 2 * y1 + y2;
        int n = count(0.25 * Math.sqrt(qx * qx + qy * qy));
        if (n > 1) {
            double h = 1.0 / n;
            double dx = h * (2 * (x1 - x0) + h * qx), dy = h * (2 * (y1 - y0) + h * qy);
            double ddx = 2 * h * h * qx, ddy = 2 * h * h * qy;
            for (int i = 1; i < n; i++) {
                if ((i & 63) == 0) {
                    double t = (double) i / n, s = 1 - t;
                    emit(s * s * x0 + 2 * s * t * x1 + t * t * x2, s * s * y0 + 2 * s * t * y1 + t * t * y2);
                    dx = h * (2 * (x1 - x0) + (2 * t + h) * qx);
                    dy = h * (2 * (y1 - y0) + (2 * t + h) * qy);
                } else {
                    emit(x + dx, y + dy);
                    dx += ddx;
                    dy += ddy;
                }
            }
        }
        emit(x2, y2);
    }

    /// Samples a cubic using the larger transformed second difference.
    @Override
    public void cubicTo(float ax, float ay, float bx, float by, float px, float py) {
        if (!open) start();
        double x0 = x, y0 = y, x1 = a * ax + b * ay + c, y1 = d * ax + e * ay + f;
        double x2 = a * bx + b * by + c, y2 = d * bx + e * by + f;
        double x3 = a * px + b * py + c, y3 = d * px + e * py + f;
        double qx = x0 - 2 * x1 + x2, qy = y0 - 2 * y1 + y2;
        double rx = x1 - 2 * x2 + x3, ry = y1 - 2 * y2 + y3;
        int n = count(0.75 * Math.sqrt(Math.max(qx * qx + qy * qy, rx * rx + ry * ry)));
        if (n > 1) {
            double h = 1.0 / n, ux = rx - qx, uy = ry - qy;
            double dddx = 6 * h * h * h * ux, dddy = 6 * h * h * h * uy;
            // Restart forward differences periodically to bound accumulated error on long curves.
            for (int base = 0; base < n; base += 64) {
                double t = (double) base / n, s = 1 - t;
                if (base != 0) {
                    emit(s*s*s*x0 + 3*s*s*t*x1 + 3*s*t*t*x2 + t*t*t*x3,
                            s*s*s*y0 + 3*s*s*t*y1 + 3*s*t*t*y2 + t*t*t*y3);
                }
                double a = 3 * (2 * t + h), b = 3 * t * (t + h) + h * h;
                double dx = h * (3 * (x1 - x0) + a * qx + b * ux);
                double dy = h * (3 * (y1 - y0) + a * qy + b * uy);
                double ddx = 6 * h * h * (qx + (t + h) * ux);
                double ddy = 6 * h * h * (qy + (t + h) * uy);
                int limit = Math.min(base + 64, n);
                for (int i = base + 1; i < limit; i++) {
                    emit(x + dx, y + dy);
                    dx += ddx;
                    dy += ddy;
                    ddx += dddx;
                    ddy += dddy;
                }
            }
        }
        emit(x3, y3);
    }

    /// Explicitly closes this contour.
    @Override
    public void closePath() {
        end(true);
    }
}
