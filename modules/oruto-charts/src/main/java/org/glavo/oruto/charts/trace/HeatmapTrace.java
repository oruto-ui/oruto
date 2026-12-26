package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable 2D scalar matrix trace rendered with a continuous {@link ColorScale} and optional ColorBar.
/// Matrix values are stored row-major in {@code z} with {@code z.size() == rows * cols}; {@code NaN} cells are transparent.
@NotNullByDefault
public final class HeatmapTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// Matrix column count.
    private final int cols;
    /// Matrix row count.
    private final int rows;
    /// Numeric X cell centers (length {@link #cols}).
    private final DoubleColumn xCenters;
    /// Numeric Y cell centers (length {@link #rows}).
    private final DoubleColumn yCenters;
    /// Optional X category labels.
    private final @Nullable CategoryColumn xLabels;
    /// Optional Y category labels.
    private final @Nullable CategoryColumn yLabels;
    /// Flat row-major matrix values (length {@code rows * cols}).
    private final DoubleColumn z;
    /// Continuous palette mapping normalized Z values.
    private final ColorScale colorScale;
    /// Optional explicit Z range minimum (auto-computed when {@code NaN}).
    private final double zMinOverride;
    /// Optional explicit Z range maximum (auto-computed when {@code NaN}).
    private final double zMaxOverride;
    /// Whether an accompanying vertical ColorBar is rendered beside the plot.
    private final boolean showColorBar;
    /// Optional caption displayed beside the ColorBar.
    private final String colorBarTitle;
    /// Whether formatted Z values are rendered inside sufficiently large cells.
    private final boolean showCellValues;
    /// Optional gap between adjacent matrix cells in logical pixels.
    private final float cellGap;
    /// Optional formatter for cell values and hover tooltips.
    private final @Nullable DoubleFunction<String> valueFormatter;
    /// Target vertical axis slot.
    private final YAxisSlot yAxis;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;
    /// Overall opacity in {@code [0, 1]}.
    private final float opacity;

    /// Constructs a validated immutable heatmap trace.
    private HeatmapTrace(String id, String name, int cols, int rows,
                         DoubleColumn xCenters, DoubleColumn yCenters,
                         @Nullable CategoryColumn xLabels, @Nullable CategoryColumn yLabels,
                         DoubleColumn z, ColorScale colorScale,
                         double zMinOverride, double zMaxOverride,
                         boolean showColorBar, String colorBarTitle, boolean showCellValues,
                         float cellGap, @Nullable DoubleFunction<String> valueFormatter,
                         YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity) {
        if (cols <= 0 || rows <= 0) {
            throw new IllegalArgumentException("Heatmap dimensions must be positive");
        }
        Objects.requireNonNull(z, "z");
        if (z.size() != cols * rows) {
            throw new IllegalArgumentException("Heatmap z size (" + z.size() + ") must equal cols * rows (" + (cols * rows) + ")");
        }
        if (xCenters.size() != cols || yCenters.size() != rows) {
            throw new IllegalArgumentException("Heatmap axis center lengths must match cols and rows");
        }
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.cols = cols;
        this.rows = rows;
        this.xCenters = xCenters;
        this.yCenters = yCenters;
        this.xLabels = xLabels;
        this.yLabels = yLabels;
        this.z = z;
        this.colorScale = Objects.requireNonNull(colorScale, "colorScale");
        this.zMinOverride = zMinOverride;
        this.zMaxOverride = zMaxOverride;
        this.showColorBar = showColorBar;
        this.colorBarTitle = Objects.requireNonNull(colorBarTitle, "colorBarTitle");
        this.showCellValues = showCellValues;
        this.cellGap = Math.max(0f, cellGap);
        this.valueFormatter = valueFormatter;
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
    }

    /// Creates a heatmap over implicit integer coordinates {@code 0..cols-1} and {@code 0..rows-1}.
    public static HeatmapTrace of(String name, int cols, int rows, DoubleColumn z) {
        return new HeatmapTrace("heat-" + NEXT_ID.getAndIncrement(), name, cols, rows,
                DoubleColumn.range(0.0, 1.0, cols), DoubleColumn.range(0.0, 1.0, rows),
                null, null, z, ColorScale.VIRIDIS, Double.NaN, Double.NaN,
                true, "", false, 0f, null, YAxisSlot.PRIMARY, true, false, 1f);
    }

    /// Creates a heatmap labeled by categorical X and Y columns.
    public static HeatmapTrace of(String name, CategoryColumn xLabels, CategoryColumn yLabels, DoubleColumn z) {
        Objects.requireNonNull(xLabels, "xLabels");
        Objects.requireNonNull(yLabels, "yLabels");
        return new HeatmapTrace("heat-" + NEXT_ID.getAndIncrement(), name, xLabels.size(), yLabels.size(),
                xLabels.asDoubleColumn(), yLabels.asDoubleColumn(), xLabels, yLabels, z,
                ColorScale.VIRIDIS, Double.NaN, Double.NaN,
                true, "", false, 0f, null, YAxisSlot.PRIMARY, true, false, 1f);
    }

    /// Creates a heatmap positioned at explicit numeric X and Y cell centers.
    public static HeatmapTrace of(String name, DoubleColumn xCenters, DoubleColumn yCenters, DoubleColumn z) {
        Objects.requireNonNull(xCenters, "xCenters");
        Objects.requireNonNull(yCenters, "yCenters");
        return new HeatmapTrace("heat-" + NEXT_ID.getAndIncrement(), name, xCenters.size(), yCenters.size(),
                xCenters, yCenters, null, null, z, ColorScale.VIRIDIS, Double.NaN, Double.NaN,
                true, "", false, 0f, null, YAxisSlot.PRIMARY, true, false, 1f);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return null; }
    @Override public YAxisSlot yAxis() { return yAxis; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return z.size(); }

    /// Matrix column count.
    public int cols() { return cols; }
    /// Matrix row count.
    public int rows() { return rows; }
    /// Numeric X cell centers.
    public DoubleColumn xCenters() { return xCenters; }
    /// Numeric Y cell centers.
    public DoubleColumn yCenters() { return yCenters; }
    /// Optional X category labels.
    public @Nullable CategoryColumn xLabels() { return xLabels; }
    /// Optional Y category labels.
    public @Nullable CategoryColumn yLabels() { return yLabels; }
    /// Flat row-major value column.
    public DoubleColumn z() { return z; }
    /// Color mapping scale.
    public ColorScale colorScale() { return colorScale; }
    /// Whether the accompanying vertical ColorBar is rendered.
    public boolean showColorBar() { return showColorBar; }
    /// ColorBar title string.
    public String colorBarTitle() { return colorBarTitle; }
    /// Whether formatted values are drawn centered inside cells.
    public boolean showCellValues() { return showCellValues; }
    /// Pixel gap between adjacent cells.
    public float cellGap() { return cellGap; }
    /// Optional value formatter for cell labels and tooltips.
    public @Nullable DoubleFunction<String> valueFormatter() { return valueFormatter; }

    /// Returns the scalar value at {@code (col, row)}.
    public double valueAt(int col, int row) {
        return z.get(row * cols + col);
    }

    /// Returns the resolved minimum Z bound used for color mapping.
    public double effectiveZMin() {
        if (Double.isFinite(zMinOverride)) return zMinOverride;
        return z.finiteCount() > 0 ? z.min() : 0.0;
    }

    /// Returns the resolved maximum Z bound used for color mapping.
    public double effectiveZMax() {
        if (Double.isFinite(zMaxOverride)) return zMaxOverride;
        double min = effectiveZMin();
        double max = z.finiteCount() > 0 ? z.max() : min + 1.0;
        return max > min ? max : min + 1.0;
    }

    /// Returns a copy with an explicit stable trace ID.
    public HeatmapTrace id(String value) {
        return new HeatmapTrace(value, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, showCellValues, cellGap,
                valueFormatter, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy using {@code scale}.
    public HeatmapTrace colorScale(ColorScale scale) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, scale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, showCellValues, cellGap,
                valueFormatter, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy fixing the color scale bounds to {@code [zMin, zMax]}.
    public HeatmapTrace zRange(double zMin, double zMax) {
        if (!Double.isFinite(zMin) || !Double.isFinite(zMax) || !(zMax > zMin)) {
            throw new IllegalArgumentException("Invalid zRange: [" + zMin + ", " + zMax + "]");
        }
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMin, zMax, showColorBar, colorBarTitle, showCellValues, cellGap,
                valueFormatter, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy toggling the vertical ColorBar.
    public HeatmapTrace showColorBar(boolean show) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, show, colorBarTitle, showCellValues, cellGap,
                valueFormatter, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy setting the ColorBar title.
    public HeatmapTrace colorBarTitle(String title) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, title, showCellValues, cellGap,
                valueFormatter, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy toggling centered cell text values.
    public HeatmapTrace showCellValues(boolean show) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, show, cellGap,
                valueFormatter, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy adjusting pixel gap between matrix cells.
    public HeatmapTrace cellGap(float px) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, showCellValues, px,
                valueFormatter, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy setting the value formatter for cell labels and tooltips.
    public HeatmapTrace valueFormatter(@Nullable DoubleFunction<String> formatter) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, showCellValues, cellGap,
                formatter, yAxis, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy binding to {@code slot}.
    public HeatmapTrace yAxis(YAxisSlot slot) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, showCellValues, cellGap,
                valueFormatter, slot, initiallyVisible, showInLegend, opacity);
    }

    /// Returns a copy setting initial visibility.
    public HeatmapTrace visible(boolean value) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, showCellValues, cellGap,
                valueFormatter, yAxis, value, showInLegend, opacity);
    }

    /// Returns a copy controlling legend visibility.
    public HeatmapTrace showInLegend(boolean value) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, showCellValues, cellGap,
                valueFormatter, yAxis, initiallyVisible, value, opacity);
    }

    /// Returns a copy setting opacity clamped to {@code [0, 1]}.
    public HeatmapTrace opacity(float value) {
        return new HeatmapTrace(id, name, cols, rows, xCenters, yCenters, xLabels, yLabels, z, colorScale,
                zMinOverride, zMaxOverride, showColorBar, colorBarTitle, showCellValues, cellGap,
                valueFormatter, yAxis, initiallyVisible, showInLegend, value);
    }
}
