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

/// Immutable filled area trace supporting either baseline fill or upper/lower confidence bands.
@NotNullByDefault
public final class AreaTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Stable trace identifier.
    private final String id;
    /// Series display name.
    private final String name;
    /// X coordinate column.
    private final DoubleColumn x;
    /// Primary/upper Y coordinate column.
    private final DoubleColumn y;
    /// Optional lower envelope column for band fills (null for single-series baseline fill).
    private final @Nullable DoubleColumn yLower;
    /// Constant baseline Y value when {@link #yLower} is null.
    private final double baseline;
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
    /// Fill alpha multiplier in {@code [0, 1]}.
    private final float fillAlpha;
    /// Whether to apply a vertical fade gradient across the filled area.
    private final boolean gradientFill;
    /// Whether to stroke the upper/primary curve outline.
    private final boolean strokeLine;
    /// Outline stroke width in logical pixels.
    private final float lineWidth;
    /// Decimation mode.
    private final DecimationMode decimation;

    /// Constructs a frozen area trace.
    private AreaTrace(String id, String name, DoubleColumn x, DoubleColumn y, @Nullable DoubleColumn yLower,
                      double baseline, @Nullable Color color, YAxisSlot yAxis, boolean initiallyVisible,
                      boolean showInLegend, float opacity, float fillAlpha, boolean gradientFill,
                      boolean strokeLine, float lineWidth, DecimationMode decimation) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = Objects.requireNonNull(x, "x");
        this.y = Objects.requireNonNull(y, "y");
        this.yLower = yLower;
        this.baseline = baseline;
        this.color = color;
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.fillAlpha = Math.clamp(fillAlpha, 0f, 1f);
        this.gradientFill = gradientFill;
        this.strokeLine = strokeLine;
        this.lineWidth = Math.max(0.5f, lineWidth);
        this.decimation = Objects.requireNonNull(decimation, "decimation");
    }

    /// Creates a single-series area filled to baseline {@code 0.0}.
    public static AreaTrace of(String name, DoubleColumn x, DoubleColumn y) {
        return new AreaTrace("area-" + NEXT_ID.getAndIncrement(), name, x, y, null, 0.0, null,
                YAxisSlot.PRIMARY, true, true, 1f, 0.22f, false, true, 1.8f, DecimationMode.AUTO);
    }

    /// Creates a single-series area over a {@link TimeColumn} axis filled to baseline {@code 0.0}.
    public static AreaTrace of(String name, TimeColumn x, DoubleColumn y) {
        return of(name, x.asDoubleColumn(), y);
    }

    /// Creates a filled range/confidence band between {@code yLower} and {@code yUpper}.
    public static AreaTrace band(String name, DoubleColumn x, DoubleColumn yLower, DoubleColumn yUpper) {
        Objects.requireNonNull(yLower, "yLower");
        return new AreaTrace("band-" + NEXT_ID.getAndIncrement(), name, x, yUpper, yLower, 0.0, null,
                YAxisSlot.PRIMARY, true, true, 1f, 0.22f, false, false, 1.5f, DecimationMode.AUTO);
    }

    /// Creates a filled range/confidence band over a {@link TimeColumn} axis.
    public static AreaTrace band(String name, TimeColumn x, DoubleColumn yLower, DoubleColumn yUpper) {
        return band(name, x.asDoubleColumn(), yLower, yUpper);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return color; }
    @Override public YAxisSlot yAxis() { return yAxis; }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return opacity; }
    @Override public int pointCount() {
        return yLower == null ? Math.min(x.size(), y.size()) : Math.min(x.size(), Math.min(y.size(), yLower.size()));
    }

    /// X coordinate column.
    public DoubleColumn x() { return x; }
    /// Primary or upper-envelope Y column.
    public DoubleColumn y() { return y; }
    /// Lower-envelope Y column, or null for baseline area fills.
    public @Nullable DoubleColumn yLower() { return yLower; }
    /// True when this trace represents a lower/upper envelope band.
    public boolean isBand() { return yLower != null; }
    /// Baseline Y coordinate used when {@link #isBand()} is false.
    public double baseline() { return baseline; }
    /// Fill alpha multiplier in {@code [0, 1]}.
    public float fillAlpha() { return fillAlpha; }
    /// Whether the fill fades vertically from top to bottom.
    public boolean gradientFill() { return gradientFill; }
    /// Whether the curve outline is stroked.
    public boolean strokeLine() { return strokeLine; }
    /// Outline stroke width in logical pixels.
    public float lineWidth() { return lineWidth; }
    /// Decimation mode.
    public DecimationMode decimation() { return decimation; }

    /// Returns a copy with an explicit stable trace ID.
    public AreaTrace id(String value) {
        return new AreaTrace(value, name, x, y, yLower, baseline, color, yAxis, initiallyVisible, showInLegend,
                opacity, fillAlpha, gradientFill, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy using a custom constant baseline (for non-band areas).
    public AreaTrace baseline(double value) {
        return new AreaTrace(id, name, x, y, yLower, value, color, yAxis, initiallyVisible, showInLegend,
                opacity, fillAlpha, gradientFill, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy with an explicit series color.
    public AreaTrace color(@Nullable Color value) {
        return new AreaTrace(id, name, x, y, yLower, baseline, value, yAxis, initiallyVisible, showInLegend,
                opacity, fillAlpha, gradientFill, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy bound to {@code slot}.
    public AreaTrace yAxis(YAxisSlot slot) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, slot, initiallyVisible, showInLegend,
                opacity, fillAlpha, gradientFill, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy with initial visibility set.
    public AreaTrace visible(boolean value) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, yAxis, value, showInLegend,
                opacity, fillAlpha, gradientFill, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy controlling legend visibility.
    public AreaTrace showInLegend(boolean value) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, yAxis, initiallyVisible, value,
                opacity, fillAlpha, gradientFill, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy with opacity clamped to {@code [0, 1]}.
    public AreaTrace opacity(float value) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, yAxis, initiallyVisible, showInLegend,
                value, fillAlpha, gradientFill, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy with the requested fill alpha multiplier.
    public AreaTrace fillAlpha(float alpha) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, yAxis, initiallyVisible, showInLegend,
                opacity, alpha, gradientFill, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy toggling vertical alpha gradient fill.
    public AreaTrace gradientFill(boolean enabled) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, yAxis, initiallyVisible, showInLegend,
                opacity, fillAlpha, enabled, strokeLine, lineWidth, decimation);
    }

    /// Returns a copy toggling outline stroking.
    public AreaTrace strokeLine(boolean enabled) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, yAxis, initiallyVisible, showInLegend,
                opacity, fillAlpha, gradientFill, enabled, lineWidth, decimation);
    }

    /// Returns a copy adjusting outline width.
    public AreaTrace lineWidth(float px) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, yAxis, initiallyVisible, showInLegend,
                opacity, fillAlpha, gradientFill, strokeLine, px, decimation);
    }

    /// Returns a copy with the requested decimation mode.
    public AreaTrace decimation(DecimationMode mode) {
        return new AreaTrace(id, name, x, y, yLower, baseline, color, yAxis, initiallyVisible, showInLegend,
                opacity, fillAlpha, gradientFill, strokeLine, lineWidth, mode);
    }
}
