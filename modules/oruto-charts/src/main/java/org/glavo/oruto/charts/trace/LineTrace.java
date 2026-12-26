package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DecimationMode;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.data.TimeColumn;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable line series supporting interpolation modes, dash patterns, markers, and zero-boxing decimation.
@NotNullByDefault
public final class LineTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// X coordinate column.
    private final DoubleColumn x;
    /// Y coordinate column.
    private final DoubleColumn y;
    /// Optional explicit series color.
    private final @Nullable Color color;
    /// Target vertical axis slot.
    private final YAxisSlot yAxis;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;
    /// Opacity in {@code [0, 1]}.
    private final float opacity;
    /// Interpolation strategy between finite points.
    private final LineInterpolation interpolation;
    /// Stroke width in logical pixels.
    private final float lineWidth;
    /// Alternating dash/gap lengths (empty for solid stroke).
    private final float @Unmodifiable [] dashPattern;
    /// Optional marker shape drawn at vertices.
    private final MarkerShape markerShape;
    /// Marker diameter in logical pixels.
    private final float markerSize;
    /// Decimation mode applied when series density exceeds plot resolution.
    private final DecimationMode decimation;

    /// Constructs a frozen line trace.
    private LineTrace(String id, String name, DoubleColumn x, DoubleColumn y, @Nullable Color color,
                      YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend, float opacity,
                      LineInterpolation interpolation, float lineWidth, float[] dashPattern,
                      MarkerShape markerShape, float markerSize, DecimationMode decimation) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = Objects.requireNonNull(x, "x");
        this.y = Objects.requireNonNull(y, "y");
        this.color = color;
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.interpolation = Objects.requireNonNull(interpolation, "interpolation");
        this.lineWidth = Math.max(0.5f, lineWidth);
        this.dashPattern = dashPattern;
        this.markerShape = Objects.requireNonNull(markerShape, "markerShape");
        this.markerSize = Math.max(0f, markerSize);
        this.decimation = Objects.requireNonNull(decimation, "decimation");
    }

    /// Creates a line trace from numeric columns.
    public static LineTrace of(String name, DoubleColumn x, DoubleColumn y) {
        return new LineTrace("line-" + NEXT_ID.getAndIncrement(), name, x, y, null,
                YAxisSlot.PRIMARY, true, true, 1f,
                LineInterpolation.LINEAR, 2f, new float[0], MarkerShape.NONE, 5f, DecimationMode.AUTO);
    }

    /// Creates a line trace over a {@link TimeColumn} horizontal axis.
    public static LineTrace of(String name, TimeColumn x, DoubleColumn y) {
        return of(name, x.asDoubleColumn(), y);
    }

    /// Convenience factory copying primitive {@code double[]} arrays.
    public static LineTrace of(String name, double[] x, double[] y) {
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
    /// Line interpolation strategy.
    public LineInterpolation interpolation() { return interpolation; }
    /// Stroke width in logical pixels.
    public float lineWidth() { return lineWidth; }
    /// Alternating dash/gap lengths (empty when solid).
    public float @Unmodifiable [] dashPattern() { return dashPattern.clone(); }
    /// True when a dash pattern is configured.
    public boolean isDashed() { return dashPattern.length > 0; }
    /// Vertex marker shape.
    public MarkerShape markerShape() { return markerShape; }
    /// Vertex marker size in logical pixels.
    public float markerSize() { return markerSize; }
    /// Decimation mode.
    public DecimationMode decimation() { return decimation; }

    /// Returns a copy with an explicit stable trace ID.
    public LineTrace id(String value) {
        return new LineTrace(value, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                interpolation, lineWidth, dashPattern, markerShape, markerSize, decimation);
    }

    /// Returns a copy with an explicit series color.
    public LineTrace color(@Nullable Color value) {
        return new LineTrace(id, name, x, y, value, yAxis, initiallyVisible, showInLegend, opacity,
                interpolation, lineWidth, dashPattern, markerShape, markerSize, decimation);
    }

    /// Returns a copy bound to {@code slot}.
    public LineTrace yAxis(YAxisSlot slot) {
        return new LineTrace(id, name, x, y, color, slot, initiallyVisible, showInLegend, opacity,
                interpolation, lineWidth, dashPattern, markerShape, markerSize, decimation);
    }

    /// Returns a copy with initial visibility set.
    public LineTrace visible(boolean value) {
        return new LineTrace(id, name, x, y, color, yAxis, value, showInLegend, opacity,
                interpolation, lineWidth, dashPattern, markerShape, markerSize, decimation);
    }

    /// Returns a copy controlling legend visibility.
    public LineTrace showInLegend(boolean value) {
        return new LineTrace(id, name, x, y, color, yAxis, initiallyVisible, value, opacity,
                interpolation, lineWidth, dashPattern, markerShape, markerSize, decimation);
    }

    /// Returns a copy with opacity clamped to {@code [0, 1]}.
    public LineTrace opacity(float value) {
        return new LineTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, value,
                interpolation, lineWidth, dashPattern, markerShape, markerSize, decimation);
    }

    /// Returns a copy with the requested interpolation mode.
    public LineTrace interpolation(LineInterpolation value) {
        return new LineTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                value, lineWidth, dashPattern, markerShape, markerSize, decimation);
    }

    /// Returns a copy with the requested stroke width in logical pixels.
    public LineTrace lineWidth(float px) {
        return new LineTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                interpolation, px, dashPattern, markerShape, markerSize, decimation);
    }

    /// Returns a copy with a defensive copy of the dash/gap pattern.
    public LineTrace dashPattern(float... dashes) {
        return new LineTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                interpolation, lineWidth, dashes.clone(), markerShape, markerSize, decimation);
    }

    /// Returns a copy enabling markers at vertices.
    public LineTrace marker(MarkerShape shape, float sizePx) {
        return new LineTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                interpolation, lineWidth, dashPattern, shape, sizePx, decimation);
    }

    /// Returns a copy with the requested decimation mode.
    public LineTrace decimation(DecimationMode mode) {
        return new LineTrace(id, name, x, y, color, yAxis, initiallyVisible, showInLegend, opacity,
                interpolation, lineWidth, dashPattern, markerShape, markerSize, mode);
    }
}
