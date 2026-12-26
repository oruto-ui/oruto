package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.data.TimeColumn;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable scatter and bubble trace supporting proportional marker areas and continuous color mapping.
@NotNullByDefault
public final class ScatterTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Stable trace identifier.
    private final String id;
    /// Series display name.
    private final String name;
    /// X coordinate column.
    private final DoubleColumn x;
    /// Y coordinate column.
    private final DoubleColumn y;
    /// Optional explicit series color (overridden per-point when {@link #colorColumn} is set).
    private final @Nullable Color color;
    /// Target vertical axis slot.
    private final YAxisSlot yAxis;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;
    /// Opacity in {@code [0, 1]}.
    private final float opacity;
    /// Marker glyph shape.
    private final MarkerShape markerShape;
    /// Base marker diameter in logical pixels when {@link #sizeColumn} is null.
    private final float markerSize;
    /// Optional numeric column mapped proportionally by area onto marker radius.
    private final @Nullable DoubleColumn sizeColumn;
    /// Minimum bubble radius in logical pixels when {@link #sizeColumn} is set.
    private final float minRadiusPx;
    /// Maximum bubble radius in logical pixels when {@link #sizeColumn} is set.
    private final float maxRadiusPx;
    /// Optional numeric column mapped onto {@link #colorScale}.
    private final @Nullable DoubleColumn colorColumn;
    /// Continuous palette used when {@link #colorColumn} is set.
    private final @Nullable ColorScale colorScale;
    /// Optional per-point text labels surfaced in hover tooltips.
    private final @Nullable CategoryColumn labels;
    /// Optional crisp border width around markers.
    private final float outlineWidth;

    /// Constructs a frozen scatter trace.
    private ScatterTrace(String id, String name, DoubleColumn x, DoubleColumn y, @Nullable Color color,
                         YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity,
                         MarkerShape markerShape, float markerSize, @Nullable DoubleColumn sizeColumn,
                         float minRadiusPx, float maxRadiusPx, @Nullable DoubleColumn colorColumn,
                         @Nullable ColorScale colorScale, @Nullable CategoryColumn labels, float outlineWidth) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = Objects.requireNonNull(x, "x");
        this.y = Objects.requireNonNull(y, "y");
        this.color = color;
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.markerShape = Objects.requireNonNull(markerShape, "markerShape");
        this.markerSize = Math.max(1f, markerSize);
        this.sizeColumn = sizeColumn;
        this.minRadiusPx = Math.max(1f, minRadiusPx);
        this.maxRadiusPx = Math.max(this.minRadiusPx, maxRadiusPx);
        this.colorColumn = colorColumn;
        this.colorScale = colorScale;
        this.labels = labels;
        this.outlineWidth = Math.max(0f, outlineWidth);
    }

    /// Creates a scatter trace from numeric X/Y columns.
    public static ScatterTrace of(String name, DoubleColumn x, DoubleColumn y) {
        return new ScatterTrace("scatter-" + NEXT_ID.getAndIncrement(), name, x, y, null,
                YAxisSlot.PRIMARY, true, true, 1f, MarkerShape.CIRCLE, 6f,
                null, 3f, 18f, null, null, null, 0f);
    }

    /// Creates a scatter trace over a {@link TimeColumn} horizontal axis.
    public static ScatterTrace of(String name, TimeColumn x, DoubleColumn y) {
        return of(name, x.asDoubleColumn(), y);
    }

    /// Convenience factory copying primitive {@code double[]} arrays.
    public static ScatterTrace of(String name, double[] x, double[] y) {
        return of(name, DoubleColumn.of(x), DoubleColumn.of(y));
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return color; }
    @Override public YAxisSlot yAxis() { return yAxis; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() { return Math.min(x.size(), y.size()); }

    /// X coordinate column.
    public DoubleColumn x() { return x; }
    /// Y coordinate column.
    public DoubleColumn y() { return y; }
    /// Marker glyph shape.
    public MarkerShape markerShape() { return markerShape; }
    /// Base marker diameter in logical pixels.
    public float markerSize() { return markerSize; }
    /// Optional bubble sizing column.
    public @Nullable DoubleColumn sizeColumn() { return sizeColumn; }
    /// Minimum bubble radius in logical pixels.
    public float minRadiusPx() { return minRadiusPx; }
    /// Maximum bubble radius in logical pixels.
    public float maxRadiusPx() { return maxRadiusPx; }
    /// Optional continuous color-mapping column.
    public @Nullable DoubleColumn colorColumn() { return colorColumn; }
    /// Continuous color scale paired with {@link #colorColumn()}.
    public @Nullable ColorScale colorScale() { return colorScale; }
    /// Optional per-point label column.
    public @Nullable CategoryColumn labels() { return labels; }
    /// Border stroke width drawn around markers.
    public float outlineWidth() { return outlineWidth; }

    /// Returns a copy with an explicit stable trace ID.
    public ScatterTrace id(String value) {
        return new ScatterTrace(value, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy with an explicit series color.
    public ScatterTrace color(@Nullable Color value) {
        return new ScatterTrace(id, name, x, y, value, yAxis, initiallyVisible, showInLegend, opacity,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy bound to {@code slot}.
    public ScatterTrace yAxis(YAxisSlot slot) {
        return new ScatterTrace(id, name, x, y, color, slot, initiallyVisible, showInLegend, opacity,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy with initial visibility set.
    public ScatterTrace visible(boolean value) {
        return new ScatterTrace(id, name, x, y, color, yAxis, value, showInLegend, opacity,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy controlling legend visibility.
    public ScatterTrace showInLegend(boolean value) {
        return new ScatterTrace(id, name, x, y, color, yAxis, initiallyVisible, value, opacity,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy with opacity clamped to {@code [0, 1]}.
    public ScatterTrace opacity(float value) {
        return new ScatterTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, value,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy changing marker shape.
    public ScatterTrace markerShape(MarkerShape value) {
        return new ScatterTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                value, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy changing fixed marker diameter in logical pixels.
    public ScatterTrace markerSize(float px) {
        return new ScatterTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                markerShape, px, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy mapping {@code sizes} proportionally by marker area into {@code [minRadiusPx, maxRadiusPx]}.
    public ScatterTrace sizeColumn(@Nullable DoubleColumn sizes, float minRadius, float maxRadius) {
        return new ScatterTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                markerShape, markerSize, sizes, minRadius, maxRadius, colorColumn, colorScale, labels, outlineWidth);
    }

    /// Returns a copy mapping {@code values} onto {@code scale} per data point.
    public ScatterTrace colorColumn(@Nullable DoubleColumn values, @Nullable ColorScale scale) {
        return new ScatterTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, values, scale, labels, outlineWidth);
    }

    /// Returns a copy attaching per-point tooltip labels.
    public ScatterTrace labels(@Nullable CategoryColumn pointLabels) {
        return new ScatterTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, pointLabels, outlineWidth);
    }

    /// Returns a copy setting marker outline border width in logical pixels.
    public ScatterTrace outlineWidth(float px) {
        return new ScatterTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                markerShape, markerSize, sizeColumn, minRadiusPx, maxRadiusPx, colorColumn, colorScale, labels, px);
    }
}
