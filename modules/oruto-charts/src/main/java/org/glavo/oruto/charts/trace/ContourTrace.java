package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable 2D scalar field contour trace using pure-Java Marching Squares with cached data-space geometry.
/// Panning and zooming re-project the cached vector bands and isolines without re-running Marching Squares.
@NotNullByDefault
public final class ContourTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Cached data-space filled polygon belonging to one contour band {@code [t_k, t_{k+1}]}.
    @NotNullByDefault
    public record BandPolygon(int levelIndex, double @Unmodifiable [] xs, double @Unmodifiable [] ys) {
        /// Number of polygon vertices.
        public int vertexCount() { return xs.length; }
    }

    /// Cached data-space isoline segment belonging to threshold {@code levelIndex}.
    @NotNullByDefault
    public record IsoSegment(int levelIndex, double x0, double y0, double x1, double y1) {}

    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// Column count ({@code >= 2}).
    private final int cols;
    /// Row count ({@code >= 2}).
    private final int rows;
    /// X grid coordinates (length {@link #cols}).
    private final DoubleColumn xCoords;
    /// Y grid coordinates (length {@link #rows}).
    private final DoubleColumn yCoords;
    /// Flat row-major scalar field values (length {@code rows * cols}).
    private final DoubleColumn z;
    /// Number of auto-generated iso-levels when {@link #customThresholds} is empty.
    private final int levelCount;
    /// Optional explicit sorted thresholds.
    private final double @Unmodifiable [] customThresholds;
    /// Color scale for filled bands and untinted isolines.
    private final ColorScale colorScale;
    /// Optional Z minimum override ({@code NaN} for auto).
    private final double zMinOverride;
    /// Optional Z maximum override ({@code NaN} for auto).
    private final double zMaxOverride;
    /// Whether filled contour bands are drawn.
    private final boolean filled;
    /// Whether crisp isoline strokes are drawn.
    private final boolean showLines;
    /// Isoline stroke width in logical pixels.
    private final float lineWidth;
    /// Optional explicit isoline color override.
    private final @Nullable Color lineColor;
    /// Whether a companion vertical ColorBar is shown.
    private final boolean showColorBar;
    /// Optional ColorBar caption.
    private final String colorBarTitle;
    /// Target vertical axis slot.
    private final YAxisSlot yAxis;
    /// Initial visibility.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;
    /// Overall opacity in {@code [0, 1]}.
    private final float opacity;

    /// Lazily computed contour thresholds and cached vector geometry.
    private volatile @Nullable CachedGeometry cache;

    /// Cached Marching Squares output independent of zoom/pan viewport transform.
    @NotNullByDefault
    public record CachedGeometry(double @Unmodifiable [] thresholds,
                                 @Unmodifiable List<BandPolygon> bands,
                                 @Unmodifiable List<IsoSegment> segments) {}

    /// Constructs a validated contour trace.
    private ContourTrace(String id, String name, int cols, int rows,
                         DoubleColumn xCoords, DoubleColumn yCoords, DoubleColumn z,
                         int levelCount, double[] customThresholds, ColorScale colorScale,
                         double zMinOverride, double zMaxOverride,
                         boolean filled, boolean showLines, float lineWidth, @Nullable Color lineColor,
                         boolean showColorBar, String colorBarTitle,
                         YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity) {
        if (cols < 2 || rows < 2) {
            throw new IllegalArgumentException("Contour grid requires at least 2x2 samples");
        }
        Objects.requireNonNull(z, "z");
        if (z.size() != cols * rows) {
            throw new IllegalArgumentException("Contour z length must equal cols * rows");
        }
        if (xCoords.size() != cols || yCoords.size() != rows) {
            throw new IllegalArgumentException("Contour axis coordinate lengths must match cols and rows");
        }
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.cols = cols;
        this.rows = rows;
        this.xCoords = xCoords;
        this.yCoords = yCoords;
        this.z = z;
        this.levelCount = Math.max(2, levelCount);
        this.customThresholds = customThresholds;
        this.colorScale = Objects.requireNonNull(colorScale, "colorScale");
        this.zMinOverride = zMinOverride;
        this.zMaxOverride = zMaxOverride;
        this.filled = filled;
        this.showLines = showLines;
        this.lineWidth = Math.max(0.5f, lineWidth);
        this.lineColor = lineColor;
        this.showColorBar = showColorBar;
        this.colorBarTitle = Objects.requireNonNull(colorBarTitle, "colorBarTitle");
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
    }

    /// Creates a contour trace over implicit integer coordinates {@code 0..cols-1}, {@code 0..rows-1}.
    public static ContourTrace of(String name, int cols, int rows, DoubleColumn z) {
        return new ContourTrace("contour-" + NEXT_ID.getAndIncrement(), name, cols, rows,
                DoubleColumn.range(0.0, 1.0, cols), DoubleColumn.range(0.0, 1.0, rows), z,
                10, new double[0], ColorScale.VIRIDIS, Double.NaN, Double.NaN,
                true, true, 1.1f, null, true, "", YAxisSlot.PRIMARY, true, false, 1f);
    }

    /// Creates a contour trace with explicit X and Y grid coordinates.
    public static ContourTrace of(String name, DoubleColumn xCoords, DoubleColumn yCoords, DoubleColumn z) {
        Objects.requireNonNull(xCoords, "xCoords");
        Objects.requireNonNull(yCoords, "yCoords");
        return new ContourTrace("contour-" + NEXT_ID.getAndIncrement(), name, xCoords.size(), yCoords.size(),
                xCoords, yCoords, z, 10, new double[0], ColorScale.VIRIDIS, Double.NaN, Double.NaN,
                true, true, 1.1f, null, true, "", YAxisSlot.PRIMARY, true, false, 1f);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return lineColor; }
    @Override public YAxisSlot yAxis() { return yAxis; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return z.size(); }

    public int cols() { return cols; }
    public int rows() { return rows; }
    public DoubleColumn xCoords() { return xCoords; }
    public DoubleColumn yCoords() { return yCoords; }
    public DoubleColumn z() { return z; }
    public int levelCount() { return levelCount; }
    public ColorScale colorScale() { return colorScale; }
    public boolean filled() { return filled; }
    public boolean showLines() { return showLines; }
    public float lineWidth() { return lineWidth; }
    public @Nullable Color lineColor() { return lineColor; }
    public boolean showColorBar() { return showColorBar; }
    public String colorBarTitle() { return colorBarTitle; }

    /// Effective minimum scalar bound.
    public double effectiveZMin() {
        if (Double.isFinite(zMinOverride)) return zMinOverride;
        return z.finiteCount() > 0 ? z.min() : 0.0;
    }

    /// Effective maximum scalar bound.
    public double effectiveZMax() {
        if (Double.isFinite(zMaxOverride)) return zMaxOverride;
        double min = effectiveZMin();
        double max = z.finiteCount() > 0 ? z.max() : min + 1.0;
        return max > min ? max : min + 1.0;
    }

    /// Bilinearly interpolates {@code z(x, y)} inside the grid, returning {@code NaN} outside or on missing cells.
    public double interpolateAt(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) return Double.NaN;
        int c = findCell(xCoords, x);
        int r = findCell(yCoords, y);
        if (c < 0 || r < 0) return Double.NaN;
        double x0 = xCoords.get(c), x1 = xCoords.get(c + 1);
        double y0 = yCoords.get(r), y1 = yCoords.get(r + 1);
        double v00 = z.get(r * cols + c);
        double v10 = z.get(r * cols + c + 1);
        double v01 = z.get((r + 1) * cols + c);
        double v11 = z.get((r + 1) * cols + c + 1);
        double tx = Math.abs(x1 - x0) > 1e-12 ? (x - x0) / (x1 - x0) : 0.0;
        double ty = Math.abs(y1 - y0) > 1e-12 ? (y - y0) / (y1 - y0) : 0.0;
        // Ignore NaN corners whose bilinear weight is zero (e.g., queries directly on a valid grid vertex or edge).
        double w00 = (1.0 - tx) * (1.0 - ty);
        double w10 = tx * (1.0 - ty);
        double w01 = (1.0 - tx) * ty;
        double w11 = tx * ty;
        double sum = 0.0;
        if (w00 > 0.0) { if (!Double.isFinite(v00)) return Double.NaN; sum += w00 * v00; }
        if (w10 > 0.0) { if (!Double.isFinite(v10)) return Double.NaN; sum += w10 * v10; }
        if (w01 > 0.0) { if (!Double.isFinite(v01)) return Double.NaN; sum += w01 * v01; }
        if (w11 > 0.0) { if (!Double.isFinite(v11)) return Double.NaN; sum += w11 * v11; }
        return sum;
    }

    /// Returns cached Marching Squares bands and isoline segments computed once lazily.
    public CachedGeometry geometry() {
        @Nullable CachedGeometry cached = cache;
        if (cached != null) return cached;
        cached = buildGeometry();
        cache = cached;
        return cached;
    }

    /// Returns a copy with an explicit stable trace ID.
    public ContourTrace id(String value) {
        return new ContourTrace(value, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy adjusting automatic iso-level count.
    public ContourTrace levels(int count) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, count, new double[0],
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy using explicit contour threshold levels.
    public ContourTrace thresholds(double... levels) {
        double[] copy = levels.clone();
        Arrays.sort(copy);
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, Math.max(2, copy.length), copy,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy using {@code scale}.
    public ContourTrace colorScale(ColorScale scale) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                scale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy fixing the scalar mapping bounds to {@code [zMin, zMax]}.
    public ContourTrace zRange(double zMin, double zMax) {
        if (!Double.isFinite(zMin) || !Double.isFinite(zMax) || !(zMax > zMin)) {
            throw new IllegalArgumentException("Invalid zRange: [" + zMin + ", " + zMax + "]");
        }
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMin, zMax, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy toggling filled contour bands.
    public ContourTrace filled(boolean value) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, value, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy toggling vector isoline strokes.
    public ContourTrace showLines(boolean value) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, value, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy setting isoline stroke width.
    public ContourTrace lineWidth(float px) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, px, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy overriding isoline color.
    public ContourTrace lineColor(@Nullable Color value) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, value,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy toggling the companion vertical ColorBar.
    public ContourTrace showColorBar(boolean value) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                value, colorBarTitle, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy setting the ColorBar title.
    public ContourTrace colorBarTitle(String title) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, title, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy binding to {@code slot}.
    public ContourTrace yAxis(YAxisSlot slot) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, slot, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy setting initial visibility.
    public ContourTrace visible(boolean value) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, value, showInLegend, opacity);
    }

    /// Returns a copy controlling legend inclusion.
    public ContourTrace showInLegend(boolean value) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, value, opacity);
    }

    /// Returns a copy setting opacity clamped to {@code [0, 1]}.
    public ContourTrace opacity(float value) {
        return new ContourTrace(id, name, cols, rows, xCoords, yCoords, z, levelCount, customThresholds,
                colorScale, zMinOverride, zMaxOverride, filled, showLines, lineWidth, lineColor,
                showColorBar, colorBarTitle, yAxis, initiallyVisible, showInLegend, value);
    }

    /// Executes exact Marching Squares isoline extraction and band polygon clipping across all valid grid cells.
    private CachedGeometry buildGeometry() {
        double zMin = effectiveZMin();
        double zMax = effectiveZMax();
        double[] levels;
        if (customThresholds.length >= 2) {
            levels = customThresholds.clone();
        } else {
            levels = new double[levelCount + 1];
            double span = zMax - zMin;
            for (int i = 0; i <= levelCount; i++) {
                levels[i] = zMin + span * ((double) i / levelCount);
            }
        }

        var bands = new ArrayList<BandPolygon>();
        var segments = new ArrayList<IsoSegment>();
        // Scratch vertex lists for half-plane Sutherland-Hodgman cell clipping.
        double[] inX = new double[8], inY = new double[8], inZ = new double[8];
        double[] tmpX = new double[8], tmpY = new double[8], tmpZ = new double[8];

        for (int r = 0; r < rows - 1; r++) {
            double y0 = yCoords.get(r);
            double y1 = yCoords.get(r + 1);
            for (int c = 0; c < cols - 1; c++) {
                double x0 = xCoords.get(c);
                double x1 = xCoords.get(c + 1);
                double v0 = z.get(r * cols + c);         // bottom-left
                double v1 = z.get(r * cols + c + 1);     // bottom-right
                double v2 = z.get((r + 1) * cols + c + 1); // top-right
                double v3 = z.get((r + 1) * cols + c);   // top-left
                if (!Double.isFinite(v0) || !Double.isFinite(v1) || !Double.isFinite(v2) || !Double.isFinite(v3)) {
                    continue;
                }
                double cellMin = Math.min(Math.min(v0, v1), Math.min(v2, v3));
                double cellMax = Math.max(Math.max(v0, v1), Math.max(v2, v3));
                double center = (v0 + v1 + v2 + v3) * 0.25;

                // Filled contour bands using 4 center-fan triangles matching Marching Squares saddle disambiguation.
                if (filled) {
                    double xc = (x0 + x1) * 0.5;
                    double yc = (y0 + y1) * 0.5;
                    int bandCount = levels.length - 1;
                    for (int k = 0; k < bandCount; k++) {
                        double lo = levels[k];
                        double hi = levels[k + 1];
                        if (cellMax < lo || cellMin > hi) continue;
                        for (int tri = 0; tri < 4; tri++) {
                            double ax, ay, az, bx, by, bz;
                            switch (tri) {
                                case 0 -> { ax = x0; ay = y0; az = v0; bx = x1; by = y0; bz = v1; }
                                case 1 -> { ax = x1; ay = y0; az = v1; bx = x1; by = y1; bz = v2; }
                                case 2 -> { ax = x1; ay = y1; az = v2; bx = x0; by = y1; bz = v3; }
                                default -> { ax = x0; ay = y1; az = v3; bx = x0; by = y0; bz = v0; }
                            }
                            double tMin = Math.min(Math.min(az, bz), center);
                            double tMax = Math.max(Math.max(az, bz), center);
                            if (tMax < lo || tMin > hi) continue;
                            inX[0] = ax; inY[0] = ay; inZ[0] = az;
                            inX[1] = bx; inY[1] = by; inZ[1] = bz;
                            inX[2] = xc; inY[2] = yc; inZ[2] = center;
                            int count = clipHalfPlane(inX, inY, inZ, 3, lo, true, tmpX, tmpY, tmpZ);
                            if (count < 3) continue;
                            count = clipHalfPlane(tmpX, tmpY, tmpZ, count, hi, false, inX, inY, inZ);
                            if (count >= 3) {
                                bands.add(new BandPolygon(k, Arrays.copyOf(inX, count), Arrays.copyOf(inY, count)));
                            }
                        }
                    }
                }

                // Marching Squares isoline segments with saddle disambiguation (cases 5 and 10).
                if (showLines) {
                    for (int k = 1; k < levels.length - 1; k++) {
                        double iso = levels[k];
                        if (iso < cellMin || iso > cellMax) continue;
                        int mask = (v0 >= iso ? 1 : 0) | (v1 >= iso ? 2 : 0)
                                | (v2 >= iso ? 4 : 0) | (v3 >= iso ? 8 : 0);
                        if (mask == 0 || mask == 15) continue;

                        double bx = lerpCoord(x0, x1, v0, v1, iso);
                        double rx = x1, ry = lerpCoord(y0, y1, v1, v2, iso);
                        double tx = lerpCoord(x0, x1, v3, v2, iso);
                        double lx = x0, ly = lerpCoord(y0, y1, v0, v3, iso);

                        switch (mask) {
                            case 1, 14 -> segments.add(new IsoSegment(k, lx, ly, bx, y0));
                            case 2, 13 -> segments.add(new IsoSegment(k, bx, y0, rx, ry));
                            case 3, 12 -> segments.add(new IsoSegment(k, lx, ly, rx, ry));
                            case 4, 11 -> segments.add(new IsoSegment(k, rx, ry, tx, y1));
                            case 6, 9 -> segments.add(new IsoSegment(k, bx, y0, tx, y1));
                            case 7, 8 -> segments.add(new IsoSegment(k, lx, ly, tx, y1));
                            case 5 -> {
                                if (center >= iso) {
                                    segments.add(new IsoSegment(k, lx, ly, tx, y1));
                                    segments.add(new IsoSegment(k, bx, y0, rx, ry));
                                } else {
                                    segments.add(new IsoSegment(k, lx, ly, bx, y0));
                                    segments.add(new IsoSegment(k, tx, y1, rx, ry));
                                }
                            }
                            case 10 -> {
                                if (center >= iso) {
                                    segments.add(new IsoSegment(k, lx, ly, bx, y0));
                                    segments.add(new IsoSegment(k, tx, y1, rx, ry));
                                } else {
                                    segments.add(new IsoSegment(k, lx, ly, tx, y1));
                                    segments.add(new IsoSegment(k, bx, y0, rx, ry));
                                }
                            }
                            default -> {}
                        }
                    }
                }
            }
        }
        return new CachedGeometry(levels, List.copyOf(bands), List.copyOf(segments));
    }

    /// Clips a convex polygon against {@code z >= threshold} (or {@code z <= threshold}).
    private static int clipHalfPlane(double[] inX, double[] inY, double[] inZ, int count,
                                     double threshold, boolean keepAbove,
                                     double[] outX, double[] outY, double[] outZ) {
        int out = 0;
        for (int i = 0; i < count; i++) {
            int j = (i + 1) % count;
            double zi = inZ[i], zj = inZ[j];
            boolean inI = keepAbove ? zi >= threshold : zi <= threshold;
            boolean inJ = keepAbove ? zj >= threshold : zj <= threshold;
            if (inI) {
                outX[out] = inX[i]; outY[out] = inY[i]; outZ[out] = zi; out++;
                if (!inJ) {
                    double t = Math.abs(zj - zi) > 1e-12 ? (threshold - zi) / (zj - zi) : 0.0;
                    outX[out] = inX[i] + (inX[j] - inX[i]) * t;
                    outY[out] = inY[i] + (inY[j] - inY[i]) * t;
                    outZ[out] = threshold;
                    out++;
                }
            } else if (inJ) {
                double t = Math.abs(zj - zi) > 1e-12 ? (threshold - zi) / (zj - zi) : 0.0;
                outX[out] = inX[i] + (inX[j] - inX[i]) * t;
                outY[out] = inY[i] + (inY[j] - inY[i]) * t;
                outZ[out] = threshold;
                out++;
            }
        }
        return out;
    }

    /// Linearly interpolates the crossing coordinate along a cell edge.
    private static double lerpCoord(double a, double b, double va, double vb, double iso) {
        double d = vb - va;
        if (Math.abs(d) < 1e-12) return (a + b) * 0.5;
        double t = Math.clamp((iso - va) / d, 0.0, 1.0);
        return a + (b - a) * t;
    }

    /// Finds grid cell index {@code i} with {@code coords[i] <= v <= coords[i+1]}, or {@code -1}.
    private static int findCell(DoubleColumn coords, double v) {
        int n = coords.size();
        if (n < 2) return -1;
        for (int i = 0; i < n - 1; i++) {
            double a = coords.get(i), b = coords.get(i + 1);
            double lo = Math.min(a, b), hi = Math.max(a, b);
            if (v >= lo && v <= hi) return i;
        }
        return -1;
    }
}
