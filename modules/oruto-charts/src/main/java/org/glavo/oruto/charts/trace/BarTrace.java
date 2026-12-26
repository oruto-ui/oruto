package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.data.TimeColumn;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable bar series supporting grouped, stacked (positive & negative separately), and overlaid layouts.
@NotNullByDefault
public final class BarTrace implements Trace {
    /// Monotonic fallback ID generator.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /// Stable trace identifier.
    private final String id;
    /// Series display name.
    private final String name;
    /// Numeric X coordinate column (category indices for categorized bars).
    private final DoubleColumn x;
    /// Optional categorical labels matching {@link #x}.
    private final @Nullable CategoryColumn categories;
    /// Bar height column.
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
    /// Fraction of each slot width occupied by bars in {@code (0.05, 1.0]}.
    private final float barWidthFraction;
    /// Rounded tip radius in logical pixels.
    private final float cornerRadius;

    /// Constructs a frozen bar trace.
    private BarTrace(String id, String name, DoubleColumn x, @Nullable CategoryColumn categories, DoubleColumn y,
                     @Nullable Color color, YAxisSlot yAxis, boolean initiallyVisible, boolean showInLegend,
                     float opacity, float barWidthFraction, float cornerRadius) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.x = Objects.requireNonNull(x, "x");
        this.categories = categories;
        this.y = Objects.requireNonNull(y, "y");
        this.color = color;
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
        this.opacity = Math.clamp(opacity, 0f, 1f);
        this.barWidthFraction = Math.clamp(barWidthFraction, 0.05f, 1f);
        this.cornerRadius = Math.max(0f, cornerRadius);
    }

    /// Creates a bar trace with numeric X coordinates.
    public static BarTrace of(String name, DoubleColumn x, DoubleColumn y) {
        return new BarTrace("bar-" + NEXT_ID.getAndIncrement(), name, x, null, y, null,
                YAxisSlot.PRIMARY, true, true, 1f, 0.72f, 3f);
    }

    /// Creates a bar trace over a {@link TimeColumn} axis.
    public static BarTrace of(String name, TimeColumn x, DoubleColumn y) {
        return of(name, x.asDoubleColumn(), y);
    }

    /// Creates a bar trace over discrete {@link CategoryColumn} slots.
    public static BarTrace categorized(String name, CategoryColumn categories, DoubleColumn y) {
        Objects.requireNonNull(categories, "categories");
        return new BarTrace("bar-" + NEXT_ID.getAndIncrement(), name, categories.asDoubleColumn(), categories, y,
                null, YAxisSlot.PRIMARY, true, true, 1f, 0.72f, 3f);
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
    /// Optional category labels.
    public @Nullable CategoryColumn categories() { return categories; }
    /// Y value (bar height) column.
    public DoubleColumn y() { return y; }
    /// Slot width fraction occupied by bars.
    public float barWidthFraction() { return barWidthFraction; }
    /// Tip corner radius in logical pixels.
    public float cornerRadius() { return cornerRadius; }

    /// Returns a copy with an explicit stable trace ID.
    public BarTrace id(String value) {
        return new BarTrace(value, name, x, categories, y, color, yAxis, initiallyVisible, showInLegend,
                opacity, barWidthFraction, cornerRadius);
    }

    /// Returns a copy with an explicit series color.
    public BarTrace color(@Nullable Color value) {
        return new BarTrace(id, name, x, categories, y, value, yAxis, initiallyVisible, showInLegend,
                opacity, barWidthFraction, cornerRadius);
    }

    /// Returns a copy bound to {@code slot}.
    public BarTrace yAxis(YAxisSlot slot) {
        return new BarTrace(id, name, x, categories, y, color, slot, initiallyVisible, showInLegend,
                opacity, barWidthFraction, cornerRadius);
    }

    /// Returns a copy with initial visibility set.
    public BarTrace visible(boolean value) {
        return new BarTrace(id, name, x, categories, y, color, yAxis, value, showInLegend,
                opacity, barWidthFraction, cornerRadius);
    }

    /// Returns a copy controlling legend visibility.
    public BarTrace showInLegend(boolean value) {
        return new BarTrace(id, name, x, categories, y, color, yAxis, initiallyVisible, value,
                opacity, barWidthFraction, cornerRadius);
    }

    /// Returns a copy with opacity clamped to {@code [0, 1]}.
    public BarTrace opacity(float value) {
        return new BarTrace(id, name, x, categories, y, color, yAxis, initiallyVisible, showInLegend,
                value, barWidthFraction, cornerRadius);
    }

    /// Returns a copy setting the bar width fraction in {@code (0.05, 1.0]}.
    public BarTrace barWidthFraction(float fraction) {
        return new BarTrace(id, name, x, categories, y, color, yAxis, initiallyVisible, showInLegend,
                opacity, fraction, cornerRadius);
    }

    /// Returns a copy setting bar tip corner radius in logical pixels.
    public BarTrace cornerRadius(float radiusPx) {
        return new BarTrace(id, name, x, categories, y, color, yAxis, initiallyVisible, showInLegend,
                opacity, barWidthFraction, radiusPx);
    }
}
