package org.glavo.oruto.scene.geometry;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.scene.LineCap;
import org.glavo.oruto.scene.LineJoin;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.scene.Stroke;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable, single-threaded conversion to closed nonzero-winding outlines.
@SuppressWarnings("exports")
@NotNullByDefault
public final class StrokeExpander implements LineSegmentSink {
    /// Workspace for the static convenience entry point.
    private static final ThreadLocal<StrokeExpander> LOCAL = ThreadLocal.withInitial(StrokeExpander::new);
    /// Current undashed contour.
    private final Points contour = new Points();
    /// Current dash and postponed seam fragment.
    private final Points dash = new Points(), first = new Points();
    /// Active style and destination.
    private @Nullable Stroke style;
    /// Borrowed output.
    private @Nullable PathSink out;
    /// Unit left normals and lengths in forward contour order.
    private double[] normalX = new double[32], normalY = new double[32], lengths = new double[32];
    /// Half width and maximum arc angle.
    private double radius, step;

    /// Creates an independent workspace.
    public StrokeExpander() {
    }

    /// Expands using thread-local storage.
    public static void expand(Path path, Stroke stroke, float tolerance, PathSink out) {
        var worker = LOCAL.get();
        if (worker.out != null) worker = new StrokeExpander();
        worker.expandInto(path, stroke, tolerance, out);
    }

    /// Emits a closed outline for each solid contour or visible dash.
    public void expandInto(Path path, Stroke stroke, float tolerance, PathSink destination) {
        style = stroke;
        radius = stroke.width() * 0.5;
        step = 2 * Math.asin(Math.min(1, Math.sqrt(tolerance / (2 * radius))));
        out = Objects.requireNonNull(destination);
        try {
            PathFlattener.flatten(path, Affine.IDENTITY, tolerance, false, this);
        } finally {
            out = null;
            style = null;
        }
    }

    /// Starts an independent dash phase.
    @Override
    public void beginContour(float x, float y) {
        contour.size = 0;
        contour.add(x, y);
    }

    /// Appends a distinct endpoint.
    @Override
    public void accept(float x0, float y0, float x1, float y1) {
        contour.add(x1, y1);
    }

    /// Completes the outline before the next contour.
    @Override
    public void endContour(boolean closed) {
        if (style.isDashed()) {
            split(closed);
        } else {
            outline(contour, closed);
        }
    }

    /// Cuts by accumulated polyline length, joining a dash that wraps the closing seam.
    private void split(boolean closed) {
        int n = style.dashCount();
        double period = 0;
        for (int i = 0; i < n; i++) period += style.dashLength(i);
        int cycle = (n & 1) == 0 ? n : n * 2;
        if (cycle != n) period *= 2;
        if (period <= 0) {
            outline(contour, closed);
            return;
        }
        double phase = style.dashOffset() % period;
        if (phase < 0) phase += period;
        if (phase >= period) phase = 0;
        int k = 0;
        while (phase > 0 && phase >= style.dashLength(k % n)) {
            phase -= style.dashLength(k % n);
            k = (k + 1) % cycle;
        }
        double left = style.dashLength(k % n) - phase;
        boolean postpone = closed && (k & 1) == 0;
        dash.size = first.size = 0;
        if (contour.size == 1 && (k & 1) == 0) outline(contour, false);
        for (int i = 1; i < contour.size; i++) {
            double x = contour.x[i - 1], y = contour.y[i - 1];
            double dx = contour.x[i] - x, dy = contour.y[i] - y;
            double length = Math.sqrt(dx * dx + dy * dy);
            for (double pos = 0; pos < length; ) {
                double to = Math.min(length, pos + left);
                if (to == pos && left > 0) throw new IllegalArgumentException("Unrepresentable dash step");
                if ((k & 1) == 0) {
                    double px = x + dx * (pos / length), py = y + dy * (pos / length);
                    dash.add(px, py);
                    if (to > pos) dash.add(x + dx * (to / length), y + dy * (to / length));
                }
                boolean boundary = left <= length - pos;
                left -= to - pos;
                pos = to;
                if (boundary) {
                    if (dash.size > 0) {
                        if (postpone) {
                            first.append(dash);
                            postpone = false;
                        } else {
                            outline(dash, false);
                        }
                        dash.size = 0;
                    }
                    k = (k + 1) % cycle;
                    left = style.dashLength(k % n);
                }
            }
        }
        if (dash.size > 0 && first.size > 0) {
            dash.append(first);
            first.size = 0;
        }
        if (dash.size > 0) outline(dash, postpone);
        if (first.size > 0) outline(first, false);
    }

    /// Emits a clockwise arc with an exact final endpoint supplied by the caller.
    private void arc(double x, double y, double nx, double ny, double angle) {
        int count = Math.max(2, (int) Math.ceil(angle / step));
        if (count > Integer.MAX_VALUE - 3) throw new IllegalArgumentException("Arc exceeds segment range");
        if (angle == Math.PI * 2) count = (count + 3) & ~3;
        else if (angle == Math.PI) count = (count + 1) & ~1;
        double cos = Math.cos(angle / count), sin = Math.sin(angle / count);
        double u = nx, v = ny;
        for (int i = 1; i < count; i++) {
            double next = u * cos + v * sin;
            v = v * cos - u * sin;
            u = next;
            if ((i & 255) == 0) {
                // Bound roundoff even for very large caps at subpixel tolerance.
                double theta = angle * i / count;
                double c = Math.cos(theta), s = Math.sin(theta);
                u = nx * c + ny * s;
                v = ny * c - nx * s;
            }
            line(x + radius * u, y + radius * v);
        }
    }

    /// Emits a local outline vertex.
    private void line(double x, double y) {
        out.lineTo((float) x, (float) y);
    }

    /// Starts a closed outline at its first join or continues an open one.
    private void vertex(double x, double y, boolean start) {
        if (start) out.moveTo((float) x, (float) y);
        else line(x, y);
    }

    /// Joins successive left offsets. The reverse traversal covers the other side.
    private void join(double x, double y, double u, double v, double nx, double ny, double available, boolean start) {
        double cross = u * ny - v * nx, dot = u * nx + v * ny;
        if (cross >= 0 && 1 + dot > 0 && 2 * radius * cross <= available * (1 + dot)) {
            // Stop both offsets at their intersection instead of tracing short edges twice.
            double scale = radius / (1 + dot);
            vertex(x + (u + nx) * scale, y + (v + ny) * scale, start);
            return;
        }
        vertex(x + u * radius, y + v * radius, start);
        if (cross > 0) {
            // Very wide strokes need the original vertex to keep the inner contour from flipping.
            line(x, y);
        } else if (style.join() == LineJoin.ROUND && dot < 1) {
            double angle = Math.acos(Math.max(-1, dot));
            if (angle <= 2 * step && dot > -0.5) {
                // A single intermediate sample lies on the normalized angle bisector.
                double scale = radius / Math.sqrt(2 + 2 * dot);
                line(x + (u + nx) * scale, y + (v + ny) * scale);
            } else {
                arc(x, y, u, v, angle);
            }
        } else if (style.join() == LineJoin.MITER && dot > -1
                && 2 / (1 + dot) <= (double) style.miterLimit() * style.miterLimit()) {
            double scale = radius / (1 + dot);
            line(x + (u + nx) * scale, y + (v + ny) * scale);
        }
        line(x + nx * radius, y + ny * radius);
    }

    /// Computes each shared edge once. Float coordinates can be squared safely in double precision.
    private void normals(Points p, boolean closed) {
        int edges = closed ? p.size : p.size - 1;
        if (edges > lengths.length) {
            normalX = new double[p.x.length];
            normalY = new double[p.x.length];
            lengths = new double[p.x.length];
        }
        for (int i = 0; i < edges; i++) {
            int j = i + 1 == p.size ? 0 : i + 1;
            double dx = (double) p.x[j] - p.x[i], dy = (double) p.y[j] - p.y[i];
            double length = Math.sqrt(dx * dx + dy * dy);
            normalX[i] = -dy / length;
            normalY[i] = dx / length;
            lengths[i] = length;
        }
    }

    /// Walks one side, then the end cap or closing corner.
    private void side(Points p, int dir, boolean closed) {
        int i = dir == 1 ? 0 : p.size - 1;
        int previous = p.size - 1;
        double extension = !closed && style.cap() == LineCap.SQUARE ? radius : 0;
        int edges = closed ? p.size : p.size - 1;
        for (int edge = 0; edge < edges; edge++) {
            int j = i + dir;
            if (j == p.size) j = 0;
            else if (j < 0) j = p.size - 1;
            int index = dir == 1 ? i : j;
            double x = p.x[i], y = p.y[i], nx = dir * normalX[index], ny = dir * normalY[index];
            if (edge == 0 && !closed) {
                vertex(x + radius * nx - extension * ny, y + radius * ny + extension * nx, dir == 1);
            } else {
                join(x, y, dir * normalX[previous], dir * normalY[previous], nx, ny,
                        Math.min(lengths[previous], lengths[index]), edge == 0);
            }
            previous = index;
            i = j;
        }
        if (closed) {
            out.closePath();
        } else {
            double u = dir * normalX[previous], v = dir * normalY[previous];
            line(p.x[i] + radius * u + extension * v, p.y[i] + radius * v - extension * u);
            if (style.cap() == LineCap.ROUND) arc(p.x[i], p.y[i], u, v, Math.PI);
        }
    }

    /// Handles point strokes separately to avoid normalizing zero vectors.
    private void outline(Points p, boolean closed) {
        if (closed && p.size > 1 && p.x[0] == p.x[p.size - 1] && p.y[0] == p.y[p.size - 1]) p.size--;
        if (p.size == 1) {
            double x = p.x[0], y = p.y[0];
            if (style.cap() == LineCap.BUTT) return;
            if (style.cap() == LineCap.ROUND) {
                out.moveTo((float) (x + radius), (float) y);
                arc(x, y, 1, 0, Math.PI * 2);
            } else {
                out.moveTo((float) (x - radius), (float) (y - radius));
                line(x - radius, y + radius);
                line(x + radius, y + radius);
                line(x + radius, y - radius);
            }
            out.closePath();
            return;
        }
        normals(p, closed);
        side(p, 1, closed);
        side(p, -1, closed);
        if (!closed) out.closePath();
    }

    /// Distinct vertices of one piece.
    @NotNullByDefault
    private static final class Points {
        /// Parallel coordinate arrays.
        private float[] x = new float[32], y = new float[32];
        /// Live vertex count.
        private int size;

        /// Drops consecutive duplicates.
        void add(double px, double py) {
            if (size != 0 && x[size - 1] == (float) px && y[size - 1] == (float) py) return;
            if (size == x.length) {
                x = Arrays.copyOf(x, size * 2);
                y = Arrays.copyOf(y, size * 2);
            }
            x[size] = (float) px;
            y[size++] = (float) py;
        }

        /// Joins adjacent pieces at a common point.
        void append(Points other) {
            for (int i = 0; i < other.size; i++) add(other.x[i], other.y[i]);
        }
    }
}
