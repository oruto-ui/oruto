package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.trace.MarkerShape;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable series rendered on a {@link PolarChartWidget} (either category radar or continuous angle/radius).
@NotNullByDefault
public final class PolarTrace {
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    private final String id;
    private final String name;
    private final @Nullable DoubleColumn thetaDegrees;
    private final DoubleColumn values;
    private final @Nullable Color color;
    private final float fillAlpha;
    private final float lineWidth;
    private final MarkerShape markerShape;
    private final float markerSize;
    private final boolean closed;
    private final float opacity;
    private final boolean initiallyVisible;
    private final boolean showInLegend;

    private PolarTrace(String id, String name, @Nullable DoubleColumn thetaDegrees, DoubleColumn values,
                       @Nullable Color color, float fillAlpha, float lineWidth,
                       MarkerShape markerShape, float markerSize, boolean closed,
                       float opacity, boolean initiallyVisible, boolean showInLegend) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.thetaDegrees = thetaDegrees;
        this.values = Objects.requireNonNull(values, "values");
        this.color = color;
        this.fillAlpha = Math.clamp(fillAlpha, 0f, 1f);
        this.lineWidth = Math.max(0.5f, lineWidth);
        this.markerShape = Objects.requireNonNull(markerShape, "markerShape");
        this.markerSize = Math.max(0f, markerSize);
        this.closed = closed;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
    }

    /// Creates a radar trace mapping values evenly around spokes {@code 0..n-1}.
    public static PolarTrace of(String name, DoubleColumn values) {
        return new PolarTrace("polar-" + NEXT_ID.getAndIncrement(), name, null, values,
                null, 0.18f, 2f, MarkerShape.CIRCLE, 5f, true, 1f, true, true);
    }

    /// Creates a polar trace using explicit angle coordinates in degrees.
    public static PolarTrace of(String name, DoubleColumn thetaDegrees, DoubleColumn rValues) {
        Objects.requireNonNull(thetaDegrees, "thetaDegrees");
        return new PolarTrace("polar-" + NEXT_ID.getAndIncrement(), name, thetaDegrees, rValues,
                null, 0.18f, 2f, MarkerShape.CIRCLE, 5f, true, 1f, true, true);
    }

    public String id() { return id; }
    public String name() { return name; }
    public @Nullable DoubleColumn thetaDegrees() { return thetaDegrees; }
    public DoubleColumn values() { return values; }
    public @Nullable Color color() { return color; }
    public float fillAlpha() { return fillAlpha; }
    public float lineWidth() { return lineWidth; }
    public MarkerShape markerShape() { return markerShape; }
    public float markerSize() { return markerSize; }
    public boolean closed() { return closed; }
    public float opacity() { return opacity; }
    public boolean initiallyVisible() { return initiallyVisible; }
    public boolean showInLegend() { return showInLegend; }

    public PolarTrace id(String v) {
        return new PolarTrace(v, name, thetaDegrees, values, color, fillAlpha, lineWidth, markerShape, markerSize, closed, opacity, initiallyVisible, showInLegend);
    }
    public PolarTrace color(@Nullable Color v) {
        return new PolarTrace(id, name, thetaDegrees, values, v, fillAlpha, lineWidth, markerShape, markerSize, closed, opacity, initiallyVisible, showInLegend);
    }
    public PolarTrace fillAlpha(float a) {
        return new PolarTrace(id, name, thetaDegrees, values, color, a, lineWidth, markerShape, markerSize, closed, opacity, initiallyVisible, showInLegend);
    }
    public PolarTrace lineWidth(float px) {
        return new PolarTrace(id, name, thetaDegrees, values, color, fillAlpha, px, markerShape, markerSize, closed, opacity, initiallyVisible, showInLegend);
    }
    public PolarTrace marker(MarkerShape shape, float px) {
        return new PolarTrace(id, name, thetaDegrees, values, color, fillAlpha, lineWidth, shape, px, closed, opacity, initiallyVisible, showInLegend);
    }
    public PolarTrace closed(boolean v) {
        return new PolarTrace(id, name, thetaDegrees, values, color, fillAlpha, lineWidth, markerShape, markerSize, v, opacity, initiallyVisible, showInLegend);
    }
    public PolarTrace opacity(float v) {
        return new PolarTrace(id, name, thetaDegrees, values, color, fillAlpha, lineWidth, markerShape, markerSize, closed, v, initiallyVisible, showInLegend);
    }
    public PolarTrace visible(boolean v) {
        return new PolarTrace(id, name, thetaDegrees, values, color, fillAlpha, lineWidth, markerShape, markerSize, closed, opacity, v, showInLegend);
    }
    public PolarTrace showInLegend(boolean v) {
        return new PolarTrace(id, name, thetaDegrees, values, color, fillAlpha, lineWidth, markerShape, markerSize, closed, opacity, initiallyVisible, v);
    }
}
